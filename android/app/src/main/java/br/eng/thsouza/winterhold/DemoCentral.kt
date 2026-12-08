package br.eng.thsouza.winterhold

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.ObserverHandle
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

// O estado compartilhado alimenta Compose e a interface web embutida.
object DemoCentral {
    const val PORT = 8790
    val store = DemoStore()
    private val main = Handler(Looper.getMainLooper())
    private var server: DemoHttpServer? = null
    private var mqtt: MqttIngress? = null
    private val mqttCommandExecutor = Executors.newSingleThreadExecutor()
    val testPresence = mutableStateMapOf<String, Pair<Boolean, Long>>()
    internal val testIrSignals = mutableStateMapOf<String, IrSignal>()
    val testRelayStates = mutableStateMapOf<String, Pair<String, Long>>()
    private val relayStateRequiredAfter = mutableStateMapOf<String, Long>()
    var testCommandStatus by mutableStateOf("")
        private set
    var testCommandPending by mutableStateOf(false)
        private set
    private var relayCommandSequence = 0
    private var expectedRelayState: Pair<String, String>? = null
    var mqttStatus by mutableStateOf("MQTT aguardando inicialização")
        private set
    var mqttSecret by mutableStateOf("")
        private set
    internal var webUsers: WebAccessUsers? = null
        private set
    private var persistence: DemoPersistence? = null
    private var delivery: AlertDelivery? = null
    fun deliveryDestination(eventId: String, contactId: String, channel: Channel): String? = delivery?.destination(eventId, contactId, channel)
    fun deliveryStatus(eventId: String, contactId: String, channel: Channel): String? =
        delivery?.status(eventId, contactId, channel)
    private var observer: ObserverHandle? = null
    private var lastSaved: String? = null
    var persistenceStatus by mutableStateOf("Carregando dados locais")
        private set
    var active by mutableStateOf(false)
        private set
    var status by mutableStateOf("Aguardando inicialização")
        private set
    var urls by mutableStateOf(emptyList<String>())
        private set

    private val saveChanges = Runnable {
        Snapshot.sendApplyNotifications()
        dispatchPending()
        save()
    }
    private val advance = object : Runnable {
        override fun run() {
            store.advance()
            store.heartbeat()
            delivery?.dispatch(store, store.events)
            refreshUrls()
            save()
            main.postDelayed(this, 5_000)
        }
    }

    fun prepare(context: Context) {
        if (persistence != null) return
        persistence = DemoPersistence(context.applicationContext).also {
            persistenceStatus = it.restore(store)
        }
        delivery = AlertDelivery(context.applicationContext).also { it.prime(store) }
        val preferences = context.applicationContext.getSharedPreferences("mqtt", Context.MODE_PRIVATE)
        mqttSecret = preferences.getString("secret", null) ?: ByteArray(18).also {
            SecureRandom().nextBytes(it)
        }.joinToString("") { "%02x".format(it) }.also {
            preferences.edit().putString("secret", it).commit()
        }
        webUsers = WebAccessUsers(context.applicationContext)
        EmbeddedBridge.prepare(context.applicationContext)
        // Persistence belongs to the app state, even when the user stops the web service.
        observer = Snapshot.registerGlobalWriteObserver {
            main.removeCallbacks(saveChanges)
            main.post(saveChanges)
        }
        save()
    }

    fun save() {
        val json = store.savedJson()
        if (json == lastSaved) return
        lastSaved = json
        persistence?.save(json) {
            main.post {
                lastSaved = null
                persistenceStatus = "Não foi possível salvar os dados locais"
            }
        }
    }
    fun dispatchPending() { delivery?.dispatch(store, store.events) }
    fun sendTest(event: AlertEvent) { delivery?.dispatchTest(store, event) }

    fun canToggleTestRelay(deviceId: String): Boolean {
        val now = System.currentTimeMillis()
        val relayAt = testRelayStates[deviceId]?.second ?: return false
        val telemetryAt = store.lastSeen[deviceId] ?: return false
        return mqttStatus.startsWith("Recebendo") &&
            !testCommandPending &&
            (relayStateRequiredAfter[deviceId]?.let { relayAt >= it } ?: true) &&
            now - relayAt in 0..15_000L &&
            now - telemetryAt in 0..15_000L
    }

    fun toggleTestRelay(deviceId: String) {
        require(deviceId.matches(Regex("[A-Za-z0-9_-]{1,40}"))) { "Identificador do dispositivo inválido" }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { toggleTestRelay(deviceId) }
            return
        }
        val broker = mqtt
        if (broker == null) {
            testCommandStatus = "MQTT indisponível; inicie a central para enviar comandos."
            return
        }
        val currentRelay = testRelayStates[deviceId]
        val telemetryAt = store.lastSeen[deviceId]
        val now = System.currentTimeMillis()
        if (!mqttStatus.startsWith("Recebendo") || currentRelay == null || telemetryAt == null ||
            (relayStateRequiredAfter[deviceId]?.let { currentRelay.second >= it } == false) ||
            now - currentRelay.second !in 0..15_000L ||
            now - telemetryAt !in 0..15_000L) {
            testCommandStatus = "Estado do relé ou telemetria desatualizados; aguardando confirmação recente do dispositivo."
            return
        }
        if (testCommandPending) {
            testCommandStatus = "Aguarde a confirmação do comando anterior."
            return
        }
        val high = currentRelay.first == "LOW"
        val value = if (high) "HIGH" else "LOW"
        val sequence = ++relayCommandSequence
        expectedRelayState = deviceId to value
        val commandStartedAt = System.currentTimeMillis()
        relayStateRequiredAfter[deviceId] = commandStartedAt
        testCommandPending = true
        testCommandStatus = "Enviando comando para $deviceId…"
        mqttCommandExecutor.execute {
            val result = runCatching {
                val topic = "winterhold/$deviceId/rele/set"
                val clients = broker.publish(topic, value.toByteArray(Charsets.UTF_8))
                require(clients > 0) { "Nenhum dispositivo inscrito em $topic" }
                Unit
            }
            main.post {
                if (relayCommandSequence != sequence) return@post
                result.fold(
                    {
                        if (expectedRelayState == (deviceId to value)) {
                            testCommandStatus = "Comando $value enviado para $deviceId; aguardando confirmação do relé."
                            main.postDelayed({
                                if (relayCommandSequence == sequence && testCommandPending) {
                                    expectedRelayState = null
                                    relayStateRequiredAfter[deviceId] = System.currentTimeMillis()
                                    testCommandPending = false
                                    testCommandStatus = "Comando enviado, mas o ESP não confirmou o estado do relé."
                                }
                            }, 5_000)
                        }
                    },
                    {
                        relayStateRequiredAfter[deviceId] = System.currentTimeMillis()
                        expectedRelayState = null
                        testCommandPending = false
                        testCommandStatus = "Falha ao enviar comando: ${it.message ?: "erro MQTT"}"
                    }
                )
            }
        }
    }

    private fun recordRelayState(deviceId: String, state: String, receivedAt: Long) {
        testRelayStates[deviceId] = state to receivedAt
        val requiredAfter = relayStateRequiredAfter[deviceId]
        if (requiredAfter != null && receivedAt >= requiredAfter) {
            if (expectedRelayState == (deviceId to state)) {
                relayStateRequiredAfter.remove(deviceId)
                expectedRelayState = null
                testCommandPending = false
                testCommandStatus = "Relé confirmado em $state."
            } else if (expectedRelayState == null) {
                relayStateRequiredAfter.remove(deviceId)
            }
        }
    }

    fun ensureStarted(context: Context) {
        prepare(context)
        EmbeddedBridge.ensureStarted()
        if (server != null) {
            if (mqtt == null) startMqtt()
            return
        }
        try {
            server = DemoHttpServer(context.applicationContext, store).also { it.start() }
            startMqtt()
            active = true
            status = "Central ativa · web na porta $PORT"
            refreshUrls()
            save()
            main.postDelayed(advance, 5_000)
        } catch (error: Exception) {
            status = "Não foi possível iniciar a web: ${error.message}"
        }
    }

    private fun startMqtt() {
        try {
            mqtt = MqttIngress(mqttSecret, { reading ->
                main.post { runCatching { store.ingest(reading); delivery?.dispatch(store, store.events); save() } }
            }, onPresence = { deviceId, detected, receivedAt ->
                main.post { testPresence[deviceId] = detected to receivedAt }
            }, onIrSignal = { signal ->
                main.post { testIrSignals[signal.deviceId] = signal }
            }, onRelayState = { deviceId, state, receivedAt ->
                main.post { recordRelayState(deviceId, state, receivedAt) }
            }).also { it.start() }
            mqttStatus = "Recebendo MQTT local (telemetria e comandos) na porta 1883"
        } catch (error: Exception) {
            mqttStatus = "MQTT indisponível: ${error.message}"
        }
    }

    fun stop() {
        EmbeddedBridge.stop()
        main.removeCallbacks(advance)
        save()
        server?.stop()
        server = null
        mqtt?.stop()
        mqtt = null
        mqttStatus = "MQTT parado"
        active = false
        urls = emptyList()
        status = "Central parada; retome para acessar pela web"
    }

    fun reportStartFailure(error: Exception) {
        status = "Não foi possível iniciar a central: ${error.message}"
    }

    fun refreshUrls() {
        if (server == null) { urls = emptyList(); return }
        val addresses = try {
            Collections.list(NetworkInterface.getNetworkInterfaces()).flatMap { network ->
                Collections.list(network.inetAddresses).filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    .map { it.hostAddress.orEmpty() }
            }.distinct().sortedBy { !InetAddress.getByName(it).isSiteLocalAddress }
        } catch (_: Exception) { emptyList() }
        urls = addresses.map { "https://$it:8792/" }
        if (urls.isEmpty()) urls = listOf("http://127.0.0.1:$PORT/")
    }
}

internal class DemoHttpServer(
    private val context: Context,
    private val store: DemoStore
) {
    private val main = Handler(Looper.getMainLooper())
    private val workers = java.util.concurrent.ThreadPoolExecutor(4, 8, 30, TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue(32))
    private lateinit var listener: ServerSocket
    private var tlsListener: ServerSocket? = null
    private val assets = mapOf(
        "/" to ("index.html" to "text/html; charset=utf-8"),
        "/index.html" to ("index.html" to "text/html; charset=utf-8"),
        "/app.js" to ("app.js" to "text/javascript; charset=utf-8"),
        "/demo.js" to ("demo.js" to "text/javascript; charset=utf-8"),
        "/styles.css" to ("styles.css" to "text/css; charset=utf-8"),
        "/favicon.svg" to ("favicon.svg" to "image/svg+xml")
    )

    fun start() {
        listener = ServerSocket().apply {
            reuseAddress = true
            bind(java.net.InetSocketAddress(InetAddress.getByName("0.0.0.0"), DemoCentral.PORT), 50)
        }
        try {
            tlsListener = WebTls.context().serverSocketFactory.createServerSocket(8792)
            accept(tlsListener!!)
            accept(listener)
        } catch (error: Exception) { listener.close(); tlsListener?.close(); throw error }
    }
    private fun accept(server: ServerSocket) {
        Thread({
            while (!server.isClosed) {
                try {
                    val socket = server.accept()
                    workers.execute { socket.use { serve(it) } }
                } catch (_: Exception) { if (server.isClosed) return@Thread }
            }
        }, "winterhold-web").apply { isDaemon = true; start() }
    }
    fun stop() {
        listener.close(); tlsListener?.close(); workers.shutdownNow()
    }

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = 5_000
            val input = BufferedInputStream(socket.getInputStream())
            val first = readLine(input) ?: return
            val parts = first.split(' ')
            if (parts.size != 3) return respond(socket, 400, "text/plain", ByteArray(0))
            val method = parts[0]
            val route = parts[1].substringBefore('?')
            val headers = mutableMapOf<String, String>()
            for (i in 0 until 32) {
                val line = readLine(input) ?: return
                if (line.isEmpty()) break
                val delimiter = line.indexOf(':')
                if (delimiter > 0) headers[line.substring(0, delimiter).lowercase(Locale.ROOT)] =
                    line.substring(delimiter + 1).trim()
            }
            if (route == "/healthz" && method == "GET") {
                return respond(socket, 200, "application/json", """{"status":"ok","mode":"android-central","service":"winterhold-apk"}""".toByteArray())
            }
            val secure = socket is javax.net.ssl.SSLSocket
            val local = socket.inetAddress.isLoopbackAddress
            val token = headers["cookie"].orEmpty().split(';').map { it.trim() }
                .firstOrNull { it.startsWith("winterhold_session=") }?.substringAfter('=').orEmpty()
            if (route.startsWith("/api/")) {
                if (!secure && !local) return respond(socket, 403, "application/json", "{\"error\":\"Use HTTPS na porta 8792\"}".toByteArray())
                if (method == "POST" && headers["x-winterhold-request"] != "1")
                    return respond(socket, 403, "application/json", ByteArray(0))
                val origin = headers["origin"]
                if (origin != null && origin != "${if (secure) "https" else "http"}://${headers["host"]}")
                    return respond(socket, 403, "application/json", ByteArray(0))
                if (route == "/api/v1/login" && method == "POST") {
                    val action = readBody(input, headers)
                    val (code, session) = DemoCentral.webUsers!!.login(action.optString("username"), action.optString("password"), socket.inetAddress.hostAddress.orEmpty())
                    return respond(socket, code, "application/json", (if (code == 200) "{\"status\":\"authenticated\"}" else
                        "{\"error\":\"${if (code == 429) "Muitas tentativas; aguarde 60 segundos" else "Usuário ou senha inválidos"}\"}").toByteArray(),
                        extra = if (session != null) "Set-Cookie: winterhold_session=$session; Path=/; HttpOnly; SameSite=Strict; Max-Age=28800${if (secure) "; Secure" else ""}\r\n" else "")
                }
                if (DemoCentral.webUsers?.acceptsSession(token) != true)
                    return respond(socket, 401, "application/json", "{\"error\":\"Entre com usuário e senha\"}".toByteArray())
                if (route == "/api/v1/logout" && method == "POST") {
                    DemoCentral.webUsers?.logout(token)
                    return respond(socket, 200, "application/json", "{}".toByteArray(), extra =
                        "Set-Cookie: winterhold_session=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0${if (secure) "; Secure" else ""}\r\n")
                }
            }
            if (route == "/api/v1/state" || route == "/api/v1/action" || route == "/api/v1/bridge") {
                try {
                    if (route == "/api/v1/bridge" && method in setOf("GET", "POST")) {
                        val settings = DeliverySettings(context)
                        require(settings.bridgeUrl.isNotBlank() && settings.bridgeToken.isNotBlank()) { "Configure a ponte" }
                        val connection = java.net.URL("${settings.bridgeUrl}/${if (method == "POST") "relink" else "status"}").openConnection() as java.net.HttpURLConnection
                        try {
                            connection.requestMethod = method
                            connection.connectTimeout = 3000; connection.readTimeout = 5000
                            connection.instanceFollowRedirects = false
                            connection.setRequestProperty("Authorization", "Bearer ${settings.bridgeToken}")
                            require(connection.responseCode in setOf(200, 202)) { "Ponte indisponível: HTTP ${connection.responseCode}" }
                            val body = java.io.ByteArrayOutputStream()
                            connection.inputStream.use { stream ->
                                val chunk = ByteArray(4096)
                                while (true) {
                                    val count = stream.read(chunk)
                                    if (count < 0) break
                                    require(body.size() + count <= 100_000) { "Resposta da ponte muito longa" }
                                    body.write(chunk, 0, count)
                                }
                            }
                            return respond(socket, 200, "application/json", body.toByteArray())
                        } finally { connection.disconnect() }
                    }
                    val json = when {
                        route == "/api/v1/state" && method == "GET" -> onMain { snapshot() }
                        route == "/api/v1/action" && method == "POST" -> {
                            val action = readBody(input, headers)
                            onMain { applyAction(action); DemoCentral.dispatchPending(); DemoCentral.save(); snapshot() }
                        }
                        else -> return respond(socket, 405, "application/json", ByteArray(0))
                    }
                    return respond(socket, 200, "application/json", json.toString().toByteArray(StandardCharsets.UTF_8))
                } catch (error: IllegalArgumentException) {
                    return respond(socket, 400, "application/json",
                        JSONObject().put("error", error.message ?: "Ação inválida").toString().toByteArray())
                }
            }
            if (method != "GET" && method != "HEAD") return respond(socket, 405, "text/plain", ByteArray(0))
            val asset = assets[route] ?: return respond(socket, 404, "text/plain", ByteArray(0))
            val body = context.assets.open(asset.first).use { it.readBytes() }
            respond(socket, 200, asset.second, body, method == "HEAD")
        } catch (error: Exception) {
            android.util.Log.w("WinterholdHttp", "HTTP/TLS request failed: ${error.javaClass.simpleName}: ${error.message?.take(160)}")
            try { respond(socket, 500, "text/plain", ByteArray(0)) } catch (_: Exception) { }
        }
    }

    private fun readBody(input: BufferedInputStream, headers: Map<String, String>): JSONObject {
        val length = headers["content-length"]?.toIntOrNull() ?: -1
        require(length in 1..8192 && headers["transfer-encoding"] == null) { "Corpo inválido" }
        val bytes = ByteArray(length)
        java.io.DataInputStream(input).readFully(bytes)
        return JSONObject(String(bytes, StandardCharsets.UTF_8))
    }
    private fun readLine(input: BufferedInputStream): String? {
        val out = java.io.ByteArrayOutputStream()
        while (out.size() < 8192) {
            val byte = input.read()
            if (byte < 0) return null
            if (byte == 10) return out.toString("UTF-8").trimEnd('\r')
            out.write(byte)
        }
        throw IllegalArgumentException("Cabeçalho muito longo")
    }

    private fun respond(socket: Socket, code: Int, type: String, body: ByteArray, head: Boolean = false, extra: String = "") {
        val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 429 -> "Too Many Requests";
            404 -> "Not Found"; 405 -> "Method Not Allowed"; else -> "Internal Server Error" }
        val header = "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "${extra}Connection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n" +
            "Referrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'none'\r\n\r\n"
        socket.getOutputStream().apply {
            write(header.toByteArray(StandardCharsets.UTF_8))
            if (!head) write(body)
            flush()
        }
    }

    private fun onMain(block: () -> JSONObject): JSONObject {
        val done = CountDownLatch(1)
        val result = AtomicReference<JSONObject>()
        val failure = AtomicReference<Throwable>()
        main.post {
            try { result.set(block()) } catch (error: Throwable) { failure.set(error) }
            finally { done.countDown() }
        }
        require(done.await(3, TimeUnit.SECONDS)) { "Central indisponível" }
        failure.get()?.let { throw it }
        return result.get()
    }

    private fun snapshot(): JSONObject {
        val battery = (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
        val memory = ActivityManager.MemoryInfo().also {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
        }
        val storage = StatFs(Environment.getDataDirectory().path)
        val uptimeMinutes = SystemClock.elapsedRealtime() / 60_000
        val health = JSONObject()
            .put("battery", battery ?: JSONObject.NULL)
            .put("memory", if (memory.totalMem > 0) ((memory.totalMem - memory.availMem) * 100 / memory.totalMem).toInt() else JSONObject.NULL)
            .put("storage", if (storage.totalBytes > 0) ((storage.totalBytes - storage.availableBytes) * 100 / storage.totalBytes).toInt() else JSONObject.NULL)
            .put("uptime", "${uptimeMinutes / 60}h ${uptimeMinutes % 60}min")
        return JSONObject()
            .put("samples", JSONArray(store.visibleReadings.map { JSONObject()
                .put("time", it.time).put("temperature", it.temperature ?: JSONObject.NULL)
                .put("humidity", it.humidity ?: JSONObject.NULL).put("voltage", it.voltage ?: JSONObject.NULL)
                .put("deviceId", it.deviceId ?: JSONObject.NULL) }))
            .put("events", JSONArray(store.events.map { JSONObject()
                .put("id", it.id).put("time", it.time)
                .put("metric", it.metric?.name?.lowercase(Locale.ROOT) ?: JSONObject.NULL)
                .put("title", it.title).put("detail", it.detail)
                .put("severity", it.severity.name.lowercase(Locale.ROOT))
                .put("resolved", it.resolved).put("simulated", it.simulated)
                .put("deviceId", it.deviceId ?: JSONObject.NULL) }))
            .put("contacts", JSONArray(store.contacts.map { JSONObject()
                .put("id", it.id).put("name", it.name).put("role", it.role)
                .put("phone", it.phone).put("email", it.email)
                .put("metrics", JSONArray(it.metrics.map { m -> m.name.lowercase(Locale.ROOT) }))
                .put("channels", JSONArray(it.channels.map { c -> c.name.lowercase(Locale.ROOT) }))
                .put("active", it.active) }))
            .put("limits", JSONObject().put("temperature", store.temperatureLimit.toInt())
                .put("humidity", store.humidityLimit.toInt()).put("nominalVoltage", store.nominalVoltage.toInt())
                .put("tolerance", store.voltageTolerance.toInt()))
            .put("enabledChannels", JSONArray(store.enabledChannels.map { it.name.lowercase(Locale.ROOT) }))
            .put("running", store.simulationRunning).put("offline", store.offlineDemo)
            .put("mode", if (store.liveMode) "esp" else "demo")
            .put("selectedDeviceId", store.currentDeviceId ?: JSONObject.NULL)
            .put("deliveries", JSONArray(store.events.flatMap { event -> store.contacts.flatMap { contact ->
                Channel.entries.mapNotNull { channel -> deliveryStatus(event, contact, channel) }
            } }.take(100)))
            .put("devices", JSONArray(store.currentEnvironments.values.sortedBy { it.name }.map { profile -> JSONObject()
                .put("id", profile.deviceId).put("name", profile.name).put("icon", profile.icon).put("favorite", profile.favorite)
                .put("lastSeen", store.lastSeen[profile.deviceId] ?: JSONObject.NULL)
                .put("online", if (store.liveMode) store.lastSeen[profile.deviceId]?.let { store.now - it in 0..15_000L } ?: false else !store.offlineDemo)
                .put("limits", JSONObject()
                    .put("temperatureMin", profile.temperatureMin).put("temperatureMax", profile.temperatureMax)
                    .put("humidityMin", profile.humidityMin).put("humidityMax", profile.humidityMax)
                    .put("voltageMin", profile.voltageMin).put("voltageMax", profile.voltageMax)) }))
            .put("physicalTests", JSONArray(if (store.liveMode)
                (store.environments.keys + DemoCentral.testPresence.keys + DemoCentral.testIrSignals.keys +
                    DemoCentral.testRelayStates.keys).distinct().sorted().map { physicalTestSnapshot(it) }
                else emptyList<JSONObject>()))
            .put("relayControl", store.selectedDeviceId?.takeIf { store.liveMode }?.let { physicalTestSnapshot(it) }
                ?: JSONObject.NULL)
            .put("mqttAvailable", DemoCentral.mqttStatus.startsWith("Recebendo"))
            .put("settings", DeliverySettings(context).let { settings -> JSONObject()
                .put("smtpHost", settings.smtpHost).put("smtpUser", settings.smtpUser).put("smtpFrom", settings.smtpFrom)
                .put("smtpConfigured", settings.smtpPassword.isNotEmpty())
                .put("bridgeRuntime", EmbeddedBridge.status).put("tlsFingerprint", WebTls.fingerprint)
                .put("bridgeUrl", settings.bridgeUrl).put("bridgeConfigured", settings.bridgeToken.isNotEmpty())
                .put("mqttSecret", DemoCentral.mqttSecret).put("mqttStatus", DemoCentral.mqttStatus)
                .put("webStatus", DemoCentral.status).put("webUrls", JSONArray(DemoCentral.urls))
                .put("smsGranted", context.checkSelfPermission(android.Manifest.permission.SEND_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                .put("notificationsGranted", android.os.Build.VERSION.SDK_INT < 33 ||
                    context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                .put("batteryExempt", CentralService.batteryExempt(context)) })
            .put("deviceHealth", health)
    }

    // Include devices seen only through PIR/IR before their first valid sensor sample.
    private fun physicalTestSnapshot(id: String): JSONObject {
        val latest = store.liveReadings.firstOrNull { it.deviceId == id }
        return JSONObject()
            .put("deviceId", id).put("name", store.environments[id]?.name ?: id)
            .put("temperature", latest?.temperature ?: JSONObject.NULL)
            .put("humidity", latest?.humidity ?: JSONObject.NULL)
            .put("lastSeen", store.lastSeen[id] ?: JSONObject.NULL)
            .put("presenceAt", DemoCentral.testPresence[id]?.second ?: JSONObject.NULL)
            .put("relayAt", DemoCentral.testRelayStates[id]?.second ?: JSONObject.NULL)
            .put("state", DemoCentral.testRelayStates[id]?.first ?: JSONObject.NULL)
            .put("available", DemoCentral.canToggleTestRelay(id))
            .put("pending", DemoCentral.testCommandPending).put("status", DemoCentral.testCommandStatus)
            .put("presence", DemoCentral.testPresence[id]?.first ?: JSONObject.NULL)
            .put("ir", DemoCentral.testIrSignals[id]?.let { signal -> JSONObject()
                .put("protocol", signal.protocol).put("bits", signal.bits).put("code", signal.code)
                .put("repeat", signal.repeat).put("receivedAt", signal.receivedAt) } ?: JSONObject.NULL)
    }

    private fun applyAction(action: JSONObject) {
        when (action.optString("type")) {
            "mode" -> { if (action.optString("value") == "demo") require(action.optBoolean("acknowledgeRealDelivery")) { "Confirme que o demo pode enviar mensagens reais" }; store.liveMode = when (action.getString("value")) {
                "esp" -> true; "demo" -> false
                else -> throw IllegalArgumentException("Modo inválido")
            }; if (!store.liveMode) store.simulationRunning = true }
            "toggleRelay" -> {
                val id = action.getString("id")
                require(store.liveMode && id == store.selectedDeviceId) { "Selecione um dispositivo real" }
                require(DemoCentral.canToggleTestRelay(id)) { "Estado do relé indisponível ou desatualizado" }
                DemoCentral.toggleTestRelay(id)
            }
            "selectedDevice" -> {
                val id = action.getString("value")
                store.selectEnvironment(id)
            }
            "saveEnvironment" -> {
                val profile = action.getJSONObject("environment")
                val limits = profile.getJSONObject("limits")
                fun number(key: String) = limits.optDouble(key, Double.NaN).toFloat()
                val environment = EnvironmentProfile(
                    deviceId = profile.optString("id"), name = profile.optString("name").trim(),
                    icon = profile.optString("icon"),
                    temperatureMin = number("temperatureMin"), temperatureMax = number("temperatureMax"),
                    humidityMin = number("humidityMin"), humidityMax = number("humidityMax"),
                    voltageMin = number("voltageMin"), voltageMax = number("voltageMax"),
                    favorite = profile.optBoolean("favorite", store.currentEnvironments[profile.optString("id")]?.favorite ?: false))
                if (store.liveMode) store.saveEnvironment(environment) else store.saveDemoEnvironment(environment)
            }
            "favoriteEnvironment" -> {
                val id = action.getString("id")
                val old = store.currentEnvironments[id] ?: throw IllegalArgumentException("Ambiente desconhecido")
                if (store.liveMode) store.saveEnvironment(old.copy(favorite = action.getBoolean("value")))
                else store.saveDemoEnvironment(old.copy(favorite = action.getBoolean("value")))
            }
            "simulateAlert" -> store.simulateAlert(metric(action.getString("metric")))
            "testAlert" -> DemoCentral.sendTest(store.simulateAlert(metric(action.getString("metric"))))
            "setDemoReading" -> store.setDemoReading(action.getString("id"), action.getDouble("temperature").toFloat(),
                action.getDouble("humidity").toFloat(), action.getDouble("voltage").toFloat())
            "deliverySettings" -> {
                val settings = DeliverySettings(context)
                val host = action.optString("smtpHost").trim(); val user = action.optString("smtpUser").trim()
                val from = action.optString("smtpFrom").trim(); val bridge = action.optString("bridgeUrl").trim()
                require(host.matches(Regex("[A-Za-z0-9.-]{0,253}")) && !user.contains('\n') &&
                    (from.isEmpty() || DeliverySettings.validEmail(from))) { "SMTP inválido" }
                settings.bridgeUrl = bridge
                settings.smtpHost = host; settings.smtpUser = user; settings.smtpFrom = from
                action.optString("smtpPassword").takeIf { it.isNotBlank() }?.let { settings.smtpPassword = it }
                action.optString("bridgeToken").takeIf { it.isNotBlank() }?.let { settings.bridgeToken = it }
            }
            "resolveAlert" -> store.resolveAlert(action.getString("id"))
            "addContact" -> {
                val name = action.getString("name").trim()
                require(name.isNotEmpty() && name.length <= 60) { "Nome inválido" }
                store.addContact(name, action.optString("role").take(60))
            }
            "contactActive" -> {
                val old = contact(action.getString("id"))
                store.updateContact(old.copy(active = action.getBoolean("value")))
            }
            "contactDestination" -> {
                val old = contact(action.getString("id"))
                store.updateContact(old.copy(phone = action.optString("phone").trim(),
                    email = action.optString("email").trim()))
            }
            "contactItem" -> {
                val old = contact(action.getString("id"))
                val value = action.getString("value")
                when (action.getString("group")) {
                    "metrics" -> {
                        val metric = metric(value)
                        store.updateContact(old.copy(metrics = if (metric in old.metrics) old.metrics - metric else old.metrics + metric))
                    }
                    "channels" -> {
                        val channel = channel(value)
                        store.updateContact(old.copy(channels = if (channel in old.channels) old.channels - channel else old.channels + channel))
                    }
                    else -> throw IllegalArgumentException("Filtro inválido")
                }
            }
            "running" -> { require(!store.liveMode); store.simulationRunning = action.getBoolean("value") }
            "offline" -> { require(!store.liveMode); if (store.offlineDemo != action.getBoolean("value")) store.simulateDisconnection() }
            "channel" -> {
                val channel = channel(action.getString("channel"))
                val enabled = action.getBoolean("value")
                if (enabled && channel !in store.enabledChannels) store.enabledChannels.add(channel)
                if (!enabled) store.enabledChannels.remove(channel)
            }
            "limit" -> {
                require(!store.liveMode)
                val value = action.getDouble("value").toFloat()
                when (action.getString("key")) {
                    "temperature" -> { require(value in 20f..35f); store.temperatureLimit = value }
                    "humidity" -> { require(value in 40f..90f); store.humidityLimit = value }
                    "nominalVoltage" -> { require(value in 100f..250f); store.nominalVoltage = value }
                    "tolerance" -> { require(value in 2f..20f); store.voltageTolerance = value }
                    else -> throw IllegalArgumentException("Limite inválido")
                }
            }
            else -> throw IllegalArgumentException("Ação desconhecida")
        }
    }

    private fun metric(value: String) = Metric.entries.firstOrNull { it.name.equals(value, true) }
        ?: throw IllegalArgumentException("Variável inválida")
    private fun channel(value: String) = Channel.entries.firstOrNull { it.name.equals(value, true) }
        ?: throw IllegalArgumentException("Canal inválido")
    private fun contact(id: String) = store.contacts.firstOrNull { it.id == id }
        ?: throw IllegalArgumentException("Perfil não encontrado")
    private fun deliveryStatus(event: AlertEvent, contact: DemoContact, channel: Channel): JSONObject? =
        DemoCentral.deliveryStatus(event.id, contact.id, channel)?.let { status -> JSONObject()
            .put("eventId", event.id).put("contactId", contact.id)
            .put("channel", channel.name.lowercase(Locale.ROOT)).put("status", status)
            .put("destination", DemoCentral.deliveryDestination(event.id, contact.id, channel).orEmpty()) }
}
