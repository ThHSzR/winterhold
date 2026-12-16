package br.eng.thsouza.winterhold

import android.util.Log
import org.json.JSONObject
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread

/** Small MQTT 3.1.1 QoS 0 broker for the local ESP devices and MQTT test clients. */
internal class MqttIngress(
    private val secret: String,
    private val onReading: (Reading) -> Unit,
    private val port: Int = 1883,
    private val onPresence: (String, Boolean, Long) -> Unit = { _, _, _ -> },
    private val onIrSignal: (IrSignal) -> Unit = {},
    private val onRelayState: (String, String, Long) -> Unit = { _, _, _ -> },
    private val onAcProtocols: (String, List<String>, Boolean) -> Unit = { _, _, _ -> },
    private val onIrResult: (String, String, Boolean, String) -> Unit = { _, _, _, _ -> }
) {
    private val slots = Semaphore(8)
    private val clients = ConcurrentHashMap<String, Client>()
    private lateinit var listener: ServerSocket

    fun start() {
        listener = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), port), 8)
        }
        thread(name = "winterhold-mqtt", isDaemon = true) {
            while (!listener.isClosed) {
                try {
                    val socket = listener.accept()
                    if (!slots.tryAcquire()) {
                        socket.close()
                        continue
                    }
                    thread(name = "winterhold-mqtt-client", isDaemon = true) {
                        var connected: Client? = null
                        try {
                            socket.use { connected = serve(it) }
                        } catch (error: Exception) {
                            Log.d("WinterholdMQTT", "Cliente encerrado", error)
                        } finally {
                            connected?.let { clients.remove(it.id, it) }
                            slots.release()
                        }
                    }
                } catch (_: Exception) {
                    if (listener.isClosed) return@thread
                }
            }
        }
    }

    fun stop() {
        if (::listener.isInitialized) listener.close()
        clients.values.toList().forEach { client ->
            clients.remove(client.id, client)
            runCatching { client.socket.close() }
        }
    }

    fun publish(topic: String, payload: ByteArray): Int {
        require(topic.isNotEmpty() && topic.none { it == '+' || it == '#' }) { "Tópico MQTT inválido" }
        require(payload.size <= 2040) { "Payload MQTT muito grande" }
        val frame = publishFrame(topic, payload)
        var delivered = 0
        clients.values.toList().filter { client ->
            client.subscriptions.any { matches(it, topic) }
        }.forEach { subscriber ->
            try {
                subscriber.send(frame)
                delivered++
            } catch (error: Exception) {
                Log.d("WinterholdMQTT", "Assinante desconectado durante publicação", error)
                if (clients.remove(subscriber.id, subscriber)) {
                    runCatching { subscriber.socket.close() }
                }
            }
        }
        return delivered
    }

    fun subscriptions(): Map<String, List<String>> = clients.values
        .filterNot { it.socket.isClosed }.associate { it.id to it.subscriptions.sorted() }

    private fun serve(socket: Socket): Client? {
        socket.soTimeout = 45_000
        val input = DataInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        val connect = readPacket(input) ?: return null
        if (connect.first != 0x10) return null
        val connection = Cursor(connect.second)
        var clientId = ""
        val code = try {
            val protocol = connection.string()
            val level = connection.byte()
            val flags = connection.byte()
            connection.short()
            clientId = connection.string()
            val username = connection.string()
            val password = connection.string()
            require(connection.remaining() == 0)
            require(protocol == "MQTT" && level == 4 && flags == 0xC2)
            require(clientId.matches(Regex("[A-Za-z0-9_-]{1,40}")))
            if (username == "winterhold" && MessageDigest.isEqual(
                    password.toByteArray(Charsets.UTF_8), secret.toByteArray(Charsets.UTF_8))) 0 else 4
        } catch (_: Exception) {
            2
        }
        output.write(byteArrayOf(0x20, 0x02, 0x00, code.toByte()))
        output.flush()
        if (code != 0) return null

        val client = Client(clientId, socket, output)
        clients.put(clientId, client)?.let { previous ->
            clients.remove(clientId, previous)
            runCatching { previous.socket.close() }
        }

        try {
        while (true) {
            val packet = readPacket(input) ?: return client
            when (packet.first ushr 4) {
                3 -> handlePublish(packet.first, packet.second)
                8 -> handleSubscribe(packet.first, packet.second, client)
                12 -> {
                    if (packet.first != 0xC0 || packet.second.isNotEmpty()) return client
                    client.send(byteArrayOf(0xD0.toByte(), 0x00))
                }
                14 -> return client
                else -> return client
            }
        }
        } finally {
            clients.remove(client.id, client)
        }
    }

    private fun handlePublish(header: Int, payload: ByteArray) {
        val qos = (header ushr 1) and 0x03
        if (qos != 0) throw IllegalArgumentException("Apenas MQTT QoS 0 é suportado")
        val message = Cursor(payload)
        val topic = message.string()
        require(topic.isNotEmpty() && topic.none { it == '+' || it == '#' }) { "Tópico inválido" }
        val body = message.rest()

        val deviceId = Regex("winterhold/([A-Za-z0-9_-]{1,40})/(.+)").matchEntire(topic)
            ?.groupValues?.get(1)
        val route = Regex("winterhold/[A-Za-z0-9_-]{1,40}/(.+)").matchEntire(topic)
            ?.groupValues?.get(1)
        try {
            when (route) {
                "leituras" -> {
                    onReading(EspTelemetry.decode(topic, body))
                    val relayState = JSONObject(body.toString(Charsets.UTF_8)).optString("rele")
                    if (relayState.isNotEmpty()) {
                        require(relayState == "HIGH" || relayState == "LOW") { "Estado do relé inválido" }
                        onRelayState(requireNotNull(deviceId), relayState, System.currentTimeMillis())
                    }
                }
                "presenca" -> {
                    require(body.size in 1..512) { "Payload de presença inválido" }
                    val json = JSONObject(body.toString(Charsets.UTF_8))
                    require(json.getString("device_id") == deviceId) { "ID de presença divergente" }
                    val presence = json.get("presence")
                    require(presence is Boolean) { "Presença deve ser boolean" }
                    onPresence(requireNotNull(deviceId), presence, System.currentTimeMillis())
                }
                "ir/recebido" -> {
                    require(body.size in 1..1024) { "Payload IR inválido" }
                    val json = JSONObject(body.toString(Charsets.UTF_8))
                    require(json.getString("device_id") == deviceId) { "ID IR divergente" }
                    val protocol = json.getString("protocol")
                    require(protocol.isNotBlank() && protocol.length <= 40) { "Protocolo IR inválido" }
                    val bits = json.getInt("bits")
                    require(bits in 0..1024) { "Tamanho IR inválido" }
                    require(json.has("value") || json.has("state")) { "Código IR ausente" }
                    val code = if (json.has("state")) json.getString("state") else json.getString("value")
                    require(code.length <= 512) { "Código IR muito longo" }
                    onIrSignal(IrSignal(requireNotNull(deviceId), protocol, bits, code,
                        json.optBoolean("repeat", false), System.currentTimeMillis(),
                        isState = json.has("state"), overflow = json.optBoolean("overflow", false),
                        acRemote = json.optJSONObject("ac")?.let { runCatching { AcRemoteProfile.fromJson(it) }.getOrNull() }))
                }
                "ir/protocolos" -> {
                    val json = JSONObject(body.toString(Charsets.UTF_8))
                    require(json.getString("device_id") == deviceId) { "ID de protocolos divergente" }
                    val entries = json.getJSONArray("protocols")
                    require(entries.length() in 1..8) { "Lista de protocolos inválida" }
                    val protocols = (0 until entries.length()).map { entries.getString(it).also { name ->
                        require(name.matches(Regex("[A-Z][A-Z0-9_]{0,39}")) && name != "UNKNOWN")
                    } }
                    onAcProtocols(requireNotNull(deviceId), protocols, json.getBoolean("reset"))
                }
                "ir/enviado" -> {
                    val json = JSONObject(body.toString(Charsets.UTF_8))
                    require(json.getString("device_id") == deviceId) { "ID de confirmação IR divergente" }
                    val requestId = json.getString("request_id")
                    require(requestId.matches(Regex("[A-Za-z0-9_-]{1,40}")))
                    onIrResult(requireNotNull(deviceId), requestId, json.getBoolean("ok"),
                        json.optString("error").take(200))
                }
                "rele/estado" -> {
                    val state = body.toString(Charsets.UTF_8)
                    require(state == "HIGH" || state == "LOW") { "Estado do relé inválido" }
                    onRelayState(requireNotNull(deviceId), state, System.currentTimeMillis())
                }
            }
        } catch (error: Exception) {
            Log.w("WinterholdMQTT", "Mensagem MQTT rejeitada: ${error.message}")
        }

        publish(topic, body)
    }

    private fun handleSubscribe(header: Int, payload: ByteArray, client: Client) {
        require(header == 0x82) { "Pacote SUBSCRIBE inválido" }
        val subscription = Cursor(payload)
        val packetId = subscription.short()
        require(packetId != 0) { "Identificador SUBSCRIBE inválido" }
        val granted = ArrayList<Byte>()
        while (subscription.remaining() > 0) {
            val filter = subscription.string()
            val qos = subscription.byte()
            if (qos != 0 || !validFilter(filter)) {
                granted.add(0x80.toByte())
            } else {
                if (client.subscriptions.add(filter)) {
                    Log.i("WinterholdMQTT", "Inscrição confirmada: ${client.id} em $filter")
                }
                granted.add(0x00)
            }
        }
        require(granted.isNotEmpty()) { "SUBSCRIBE sem tópicos" }
        val response = byteArrayOf(0x90.toByte(), (2 + granted.size).toByte(),
            (packetId ushr 8).toByte(), packetId.toByte()) + granted.toByteArray()
        client.send(response)
    }

    private fun validFilter(filter: String): Boolean {
        if (filter.isEmpty()) return false
        val levels = filter.split('/')
        return levels.withIndex().all { (index, level) ->
            when {
                level == "#" -> index == levels.lastIndex
                level.contains('#') -> false
                level == "+" -> true
                level.contains('+') -> false
                else -> true
            }
        }
    }

    private fun matches(filter: String, topic: String): Boolean {
        val filters = filter.split('/')
        val topics = topic.split('/')
        for (index in filters.indices) {
            if (filters[index] == "#") return true
            if (index >= topics.size) return false
            if (filters[index] != "+" && filters[index] != topics[index]) return false
        }
        return filters.size == topics.size
    }

    private fun publishFrame(topic: String, payload: ByteArray): ByteArray {
        val topicBytes = topic.toByteArray(Charsets.UTF_8)
        val body = byteArrayOf((topicBytes.size ushr 8).toByte(), topicBytes.size.toByte()) +
            topicBytes + payload
        return frame(0x30, body)
    }

    private fun frame(header: Int, payload: ByteArray): ByteArray {
        require(payload.size <= 2048) { "Pacote MQTT muito grande" }
        val output = java.io.ByteArrayOutputStream(payload.size + 4)
        output.write(header)
        var remaining = payload.size
        do {
            var digit = remaining % 128
            remaining /= 128
            if (remaining > 0) digit = digit or 0x80
            output.write(digit)
        } while (remaining > 0)
        output.write(payload)
        return output.toByteArray()
    }

    private fun readPacket(input: DataInputStream): Pair<Int, ByteArray>? {
        val header = input.read()
        if (header < 0) return null
        var length = 0
        var multiplier = 1
        repeat(4) {
            val digit = input.readUnsignedByte()
            length += (digit and 127) * multiplier
            if (digit and 128 == 0) {
                require(length <= 2048) { "Pacote MQTT muito grande" }
                return header to ByteArray(length).also { input.readFully(it) }
            }
            multiplier *= 128
        }
        throw IllegalArgumentException("Tamanho MQTT inválido")
    }

    private class Client(val id: String, val socket: Socket, private val output: OutputStream) {
        val subscriptions = CopyOnWriteArraySet<String>()
        private val outputLock = Any()

        fun send(packet: ByteArray) {
            synchronized(outputLock) {
                output.write(packet)
                output.flush()
            }
        }
    }

    private class Cursor(private val bytes: ByteArray) {
        private var index = 0
        fun remaining() = bytes.size - index
        fun byte(): Int {
            require(remaining() >= 1)
            return bytes[index++].toInt() and 255
        }
        fun short() = (byte() shl 8) or byte()
        fun string(): String {
            val length = short()
            require(length <= remaining())
            return String(bytes, index, length, Charsets.UTF_8).also { index += length }
        }
        fun rest() = bytes.copyOfRange(index, bytes.size)
    }
}
