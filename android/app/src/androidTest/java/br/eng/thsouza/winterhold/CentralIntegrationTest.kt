package br.eng.thsouza.winterhold

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.Socket
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class CentralIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private var session = ""
    private val testPassword = "Test-only-long-password-2026"
    private var testUserId: String? = null
    private var originalState: String? = null
    private var originalSettings: List<String>? = null
    @org.junit.Before fun authenticate() {
        instrumentation.runOnMainSync {
            DemoCentral.ensureStarted(context)
            originalState = DemoCentral.store.savedJson()
            val settings = DeliverySettings(context)
            originalSettings = listOf(settings.smtpHost, settings.smtpUser, settings.smtpFrom, settings.bridgeUrl)
            DemoCentral.store.contacts.clear() // MQTT fixtures must never notify real recipients.
            DemoCentral.webUsers!!.users.firstOrNull { it.username == "instrumentation" }?.let { DemoCentral.webUsers!!.delete(it.id) }
            testUserId = DemoCentral.webUsers!!.add("Instrumentation", "instrumentation", testPassword).id
        }
        val connection = URL("http://127.0.0.1:8790/api/v1/login").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"; connection.doOutput = true
        connection.setRequestProperty("X-Winterhold-Request", "1")
        connection.outputStream.use { it.write(JSONObject().put("username", "admin").put("password", "admin").toString().toByteArray()) }
        assertEquals(200, connection.responseCode)
        session = connection.getHeaderField("Set-Cookie").substringBefore(';')
        connection.disconnect()
    }
    @org.junit.After fun cleanupAccount() {
        instrumentation.runOnMainSync {
            testUserId?.let { DemoCentral.webUsers?.delete(it) }
            originalState?.let { DemoCentral.store.restoreJson(it); DemoCentral.save() }
            originalSettings?.let { values -> DeliverySettings(context).apply {
                smtpHost = values[0]; smtpUser = values[1]; smtpFrom = values[2]; bridgeUrl = values[3]
            } }
        }
    }
    private fun request(path: String, action: String? = null): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:8790$path").openConnection() as HttpURLConnection
        try {
            connection.setRequestProperty("Cookie", session)
            connection.setRequestProperty("X-Winterhold-Request", "1")
            connection.connectTimeout = 2_000
            connection.readTimeout = 4_000
            if (action != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(action.toByteArray()) }
            }
            val code = connection.responseCode
            val body = (if (code < 400) connection.inputStream else connection.errorStream)
                .bufferedReader().use { it.readText() }
            return code to body
        } finally { connection.disconnect() }
    }

    private fun awaitCondition(check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        var lastError: Throwable? = null
        while (System.currentTimeMillis() < deadline) {
            if (runCatching(check).onFailure { lastError = it }.getOrDefault(false)) return
            Thread.sleep(100)
        }
        throw AssertionError("Central não atingiu o estado esperado: ${DemoCentral.status}", lastError)
    }

    private fun publishMqttSample() {
        fun field(value: String) = byteArrayOf((value.length shr 8).toByte(), value.length.toByte()) + value.toByteArray()
        val connectBody = field("MQTT") + byteArrayOf(4, 0xC2.toByte(), 0, 30) +
            field("ci-esp") + field("winterhold") + field(DemoCentral.mqttSecret)
        require(connectBody.size < 128)
        val payload = """{"device_id":"ci-esp","timestamp":null,"temperatura_c":31.5,"umidade_pct":55}""".toByteArray()
        val publishBody = field("winterhold/ci-esp/leituras") + payload
        val length = ByteArrayOutputStream().apply {
            var remaining = publishBody.size
            do {
                var digit = remaining % 128
                remaining /= 128
                if (remaining > 0) digit = digit or 128
                write(digit)
            } while (remaining > 0)
        }.toByteArray()
        Socket("127.0.0.1", 1883).use { socket ->
            socket.soTimeout = 2_000
            socket.getOutputStream().write(byteArrayOf(0x10, connectBody.size.toByte()) + connectBody)
            val reply = ByteArray(4)
            java.io.DataInputStream(socket.getInputStream()).readFully(reply)
            assertArrayEquals(byteArrayOf(0x20, 2, 0, 0), reply)
            socket.getOutputStream().write(byteArrayOf(0x30) + length + publishBody)
            socket.getOutputStream().flush()
        }
    }

    private fun mqttString(value: String) = byteArrayOf((value.length shr 8).toByte(), value.length.toByte()) +
        value.toByteArray()

    private fun mqttPacket(header: Int, body: ByteArray): ByteArray {
        val remaining = ByteArrayOutputStream().apply {
            var length = body.size
            do {
                var digit = length % 128
                length /= 128
                if (length > 0) digit = digit or 128
                write(digit)
            } while (length > 0)
        }.toByteArray()
        return byteArrayOf(header.toByte()) + remaining + body
    }

    private fun connectMqtt(clientId: String, port: Int = 1883, secret: String = DemoCentral.mqttSecret): Socket {
        val socket = Socket("127.0.0.1", port).apply { soTimeout = 2_000 }
        val body = mqttString("MQTT") + byteArrayOf(4, 0xC2.toByte(), 0, 30) +
            mqttString(clientId) + mqttString("winterhold") + mqttString(secret)
        socket.getOutputStream().write(mqttPacket(0x10, body))
        val response = ByteArray(4)
        java.io.DataInputStream(socket.getInputStream()).readFully(response)
        assertArrayEquals(byteArrayOf(0x20, 2, 0, 0), response)
        return socket
    }

    private fun readMqttPacket(socket: Socket): Pair<Int, ByteArray> {
        val input = java.io.DataInputStream(socket.getInputStream())
        val header = input.readUnsignedByte()
        var length = 0
        var multiplier = 1
        while (true) {
            val digit = input.readUnsignedByte()
            length += (digit and 127) * multiplier
            if (digit and 128 == 0) break
            multiplier *= 128
        }
        return header to ByteArray(length).also { input.readFully(it) }
    }

    private fun publishMqttTopic(socket: Socket, topic: String, payload: ByteArray) {
        socket.getOutputStream().write(mqttPacket(0x30, mqttString(topic) + payload))
        socket.getOutputStream().flush()
    }

    @Test fun mqttReconnectRequiresResubscriptionAndOldSocketCannotRemoveTheNewSession() {
        // A separate broker and fake ESP: no physical relay or real recipients.
        val broker = MqttIngress("isolated-mqtt-key", {}, port = 1886)
        broker.start()
        val topic = "winterhold/isolated-esp/rele/set"
        fun subscribe(socket: Socket, packetId: Int) {
            socket.getOutputStream().write(mqttPacket(0x82,
                byteArrayOf(0, packetId.toByte()) + mqttString(topic) + byteArrayOf(0)))
            assertEquals(0x90, readMqttPacket(socket).first)
        }
        try {
            connectMqtt("isolated-esp", 1886, "isolated-mqtt-key").use { old ->
                subscribe(old, 1)
                assertEquals(listOf(topic), broker.subscriptions()["isolated-esp"])
                assertEquals(1, broker.publish(topic, "HIGH".toByteArray()))
                assertEquals(0x30, readMqttPacket(old).first)
                connectMqtt("isolated-esp", 1886, "isolated-mqtt-key").use { fresh ->
                    awaitCondition { broker.subscriptions()["isolated-esp"] == emptyList<String>() }
                    assertEquals(0, broker.publish(topic, "LOW".toByteArray()))
                    subscribe(fresh, 2)
                    old.close()
                    assertEquals(1, broker.publish(topic, "LOW".toByteArray()))
                    assertEquals(0x30, readMqttPacket(fresh).first)
                    assertEquals(listOf(topic), broker.subscriptions()["isolated-esp"])
                }
            }
            awaitCondition { broker.subscriptions().isEmpty() }
        } finally {
            broker.stop()
        }
    }

    @Test fun protocolLearningAndSearchConfigureTheExistingControlsAndSchedules() {
        val id = "ci-ir-learning"
        instrumentation.runOnMainSync {
            DemoCentral.store.liveMode = true
            DemoCentral.store.acSchedules.clear()
            DemoCentral.store.saveEnvironment(EnvironmentProfile(id, "Aprendizado IR"))
            DemoCentral.store.selectEnvironment(id)
            DemoCentral.testIrSignals.remove(id)
            DemoCentral.store.acRemotes.remove(id)
            DemoCentral.supportedAcProtocols.remove(id)
        }
        try {
            connectMqtt("ci-ir-commands").use { subscriber ->
                subscriber.getOutputStream().write(mqttPacket(0x82,
                    byteArrayOf(0, 1) + mqttString("winterhold/$id/ir/enviar") + byteArrayOf(0)))
                assertEquals(0x90, readMqttPacket(subscriber).first)
                connectMqtt("ci-ir-original").use { publisher ->
                    fun publish(suffix: String, json: JSONObject) = publishMqttTopic(publisher,
                        "winterhold/$id/ir/$suffix", json.put("device_id", id).toString().toByteArray())
                    fun action(type: String, extra: (JSONObject) -> Unit = {}): Int {
                        val json = JSONObject().put("type", type).put("id", id)
                        extra(json)
                        return request("/api/v1/action", json.toString()).first
                    }
                    fun emitted(): JSONObject {
                        val packet = readMqttPacket(subscriber)
                        assertEquals(0x30, packet.first)
                        val bytes = packet.second
                        val size = ((bytes[0].toInt() and 255) shl 8) or (bytes[1].toInt() and 255)
                        assertEquals("winterhold/$id/ir/enviar", String(bytes, 2, size))
                        return JSONObject(String(bytes, 2 + size, bytes.size - 2 - size))
                    }
                    fun acknowledge(command: JSONObject) {
                        publish("enviado", JSONObject().put("request_id", command.getString("request_id")).put("ok", true))
                        awaitCondition { !DemoCentral.acRemotePending(id) }
                    }

                    publish("protocolos", JSONObject().put("reset", true)
                        .put("protocols", org.json.JSONArray(listOf("COOLIX", "DAIKIN152", "GREE"))))
                    awaitCondition { DemoCentral.supportedAcProtocols[id]?.size == 3 }
                    assertEquals(200, action("beginIrLearning"))
                    val captured = AcRemoteProfile("DAIKIN152", model = 1, power = true, temperature = 24)
                    publish("recebido", JSONObject().put("protocol", "DAIKIN152").put("bits", 152)
                        .put("repeat", false).put("state", "00112233445566778899AABBCCDDEEFF102030")
                        .put("ac", captured.json()))
                    awaitCondition { DemoCentral.store.acRemotes[id]?.protocol == "DAIKIN152" }
                    assertEquals(captured, DemoCentral.store.acRemotes[id])
                    assertFalse(DemoCentral.learningIr[id] == true)
                    val fullSignal = DemoCentral.testIrSignals.getValue(id)
                    publish("recebido", JSONObject().put("protocol", "DAIKIN152").put("bits", 0)
                        .put("repeat", true).put("value", "0xFFFFFFFFFFFFFFFF"))
                    Thread.sleep(100)
                    assertEquals(fullSignal, DemoCentral.testIrSignals[id])

                    // The normal temperature/power endpoints now synthesize commands for the learned protocol.
                    assertEquals(200, action("setAcTemperature") { it.put("temperature", 21) })
                    val temperature = emitted()
                    assertEquals("ac", temperature.getString("kind"))
                    assertEquals("DAIKIN152", temperature.getString("protocol"))
                    assertEquals(21, temperature.getInt("temperature"))
                    assertFalse(temperature.has("state"))
                    acknowledge(temperature)
                    assertEquals(200, action("setAcPower") { it.put("power", false) })
                    val off = emitted()
                    assertEquals("DAIKIN152", off.getString("protocol"))
                    assertFalse(off.getBoolean("power"))
                    acknowledge(off)

                    // Schedules use that same configured path.
                    instrumentation.runOnMainSync {
                        DemoCentral.store.saveSchedule(AcSchedule("ci-learn-schedule", id, setOf(1), "12:00", "13:00"))
                        DemoCentral.runAcSchedules(java.util.Calendar.getInstance().apply {
                            set(2026, java.util.Calendar.DECEMBER, 14, 12, 30)
                        })
                    }
                    val scheduled = emitted()
                    assertEquals("DAIKIN152", scheduled.getString("protocol"))
                    assertEquals(21, scheduled.getInt("temperature"))
                    assertTrue(scheduled.getBoolean("power"))
                    acknowledge(scheduled)

                    // Search leaves the active configuration untouched until the user confirms a tested candidate.
                    assertEquals(200, action("stepAcProtocol") { it.put("direction", 1) })
                    assertEquals(200, action("stepAcProtocol") { it.put("direction", 1) })
                    assertEquals("GREE", DemoCentral.acCandidateFor(id)?.protocol)
                    assertEquals(400, action("confirmAcProtocol") { it.put("protocol", "GREE").put("model", 1) })
                    assertEquals(200, action("testAcProtocol") { it.put("model", 2) })
                    val test = emitted()
                    assertEquals("GREE", test.getString("protocol"))
                    assertEquals(2, test.getInt("model"))
                    assertEquals("DAIKIN152", DemoCentral.store.acRemotes[id]?.protocol)
                    acknowledge(test)
                    assertEquals(200, action("confirmAcProtocol") { it.put("protocol", "GREE").put("model", 2) })
                    assertEquals(200, action("setAcPower") { it.put("power", false) })
                    val configured = emitted()
                    assertEquals("GREE", configured.getString("protocol"))
                    assertEquals(2, configured.getInt("model"))
                    acknowledge(configured)
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                DemoCentral.testIrSignals.remove(id)
                DemoCentral.supportedAcProtocols.remove(id)
                DemoCentral.acCandidates.remove(id)
                DemoCentral.testedAcCandidates.remove(id)
                DemoCentral.learningIr.remove(id)
                DemoCentral.learnedIrStatuses.remove(id)
            }
        }
    }

    @Test fun scheduledAirUsesTemperatureOfScheduledRoom() {
        instrumentation.runOnMainSync {
            DemoCentral.store.liveMode = true
            DemoCentral.store.saveEnvironment(EnvironmentProfile("ci-sched-a", "Sala A"))
            DemoCentral.store.saveEnvironment(EnvironmentProfile("ci-sched-b", "Sala B"))
            DemoCentral.store.selectEnvironment("ci-sched-b")
        }
        connectMqtt("ci-schedule-subscriber").use { subscriber ->
            val subscribeBody = byteArrayOf(0, 7) + mqttString("winterhold/+/ir/enviar") + byteArrayOf(0)
            subscriber.getOutputStream().write(mqttPacket(0x82, subscribeBody))
            assertEquals(0x90, readMqttPacket(subscriber).first)
            instrumentation.runOnMainSync {
                DemoCentral.sendTestAc("ci-sched-a", true, 18)
                DemoCentral.sendTestAc("ci-sched-b", true, 28)
            }
            readMqttPacket(subscriber)
            readMqttPacket(subscriber)
            assertEquals(18, DemoCentral.acTemperatureFor("ci-sched-a"))
            assertEquals(28, DemoCentral.acTemperatureFor("ci-sched-b"))
            val schedule = AcSchedule("ci-schedule-a", "ci-sched-a", setOf(1), "12:00", "13:00")
            instrumentation.runOnMainSync {
                DemoCentral.store.saveSchedule(schedule)
                val monday = java.util.Calendar.getInstance().apply {
                    set(2026, java.util.Calendar.DECEMBER, 14, 12, 30)
                }
                DemoCentral.runAcSchedules(monday)
            }
            val packet = readMqttPacket(subscriber).second
            val topicLength = ((packet[0].toInt() and 255) shl 8) or (packet[1].toInt() and 255)
            assertEquals("winterhold/ci-sched-a/ir/enviar", String(packet, 2, topicLength))
            val command = JSONObject(String(packet, 2 + topicLength, packet.size - 2 - topicLength))
            assertEquals("0xB21F18", command.getString("value"))
        }
    }

    @Test fun mqttBrokerRoutesPublishedTopicsToSubscribers() {
        instrumentation.runOnMainSync {
            DemoCentral.store.liveMode = true
            DemoCentral.testRelayStates.remove("ci-esp")
            DemoCentral.store.lastSeen.remove("ci-esp")
        }
        assertFalse(DemoCentral.canToggleTestRelay("ci-esp"))
        connectMqtt("ci-subscriber").use { subscriber ->
            val filter = "winterhold/ci-esp/#"
            val subscribeBody = byteArrayOf(0, 1) + mqttString(filter) + byteArrayOf(0)
            subscriber.getOutputStream().write(mqttPacket(0x82, subscribeBody))
            val suback = readMqttPacket(subscriber)
            assertEquals(0x90, suback.first)
            assertArrayEquals(byteArrayOf(0, 1, 0), suback.second)

            connectMqtt("ci-publisher").use { publisher ->
                val topic = "winterhold/ci-esp/presenca"
                val payload = """{"device_id":"ci-esp","presence":true}""".toByteArray()
                publishMqttTopic(publisher, topic, payload)
                val publication = readMqttPacket(subscriber)
                assertEquals(0x30, publication.first)
                val topicLength = ((publication.second[0].toInt() and 255) shl 8) or
                    (publication.second[1].toInt() and 255)
                assertEquals(topic, String(publication.second, 2, topicLength))
                assertEquals(String(payload), String(publication.second, 2 + topicLength,
                    publication.second.size - 2 - topicLength))
                awaitCondition { DemoCentral.testPresence["ci-esp"]?.first == true }

                publishMqttTopic(publisher, "winterhold/ci-presence-only/presenca",
                    """{"device_id":"ci-presence-only","presence":false}""".toByteArray())
                awaitCondition { DemoCentral.testPresence["ci-presence-only"]?.first == false }
                val diagnostics = JSONObject(request("/api/v1/state").second).getJSONArray("physicalTests")
                val presenceOnly = (0 until diagnostics.length()).map { diagnostics.getJSONObject(it) }
                    .first { it.getString("deviceId") == "ci-presence-only" }
                assertFalse(presenceOnly.getBoolean("presence"))
                assertTrue(presenceOnly.getLong("presenceAt") > 0)
                assertTrue(presenceOnly.isNull("temperature"))
                assertTrue(presenceOnly.isNull("humidity"))
                assertFalse(presenceOnly.getBoolean("available"))
                assertEquals(400, request("/api/v1/action",
                    """{"type":"toggleRelay","id":"ci-presence-only"}""").first)
                instrumentation.runOnMainSync { DemoCentral.testPresence.remove("ci-presence-only") }

                val irTopic = "winterhold/ci-esp/ir/recebido"
                val irPayload = """{"device_id":"ci-esp","protocol":"DAIKIN","bits":152,"repeat":false,"state":"11DA2700"}""".toByteArray()
                publishMqttTopic(publisher, irTopic, irPayload)
                readMqttPacket(subscriber)
                awaitCondition { DemoCentral.testIrSignals["ci-esp"]?.protocol == "DAIKIN" }

                val relayTopic = "winterhold/ci-esp/rele/estado"
                publishMqttTopic(publisher, relayTopic, "LOW".toByteArray())
                readMqttPacket(subscriber)
                awaitCondition { DemoCentral.testRelayStates["ci-esp"]?.first == "LOW" }

                val readingTopic = "winterhold/ci-esp/leituras"
                val reading = """{"device_id":"ci-esp","timestamp":null,"temperatura_c":24.0,"umidade_pct":50.0,"rele":"LOW"}""".toByteArray()
                publishMqttTopic(publisher, readingTopic, reading)
                readMqttPacket(subscriber)
                awaitCondition {
                    DemoCentral.store.lastSeen["ci-esp"] != null &&
                        DemoCentral.testRelayStates["ci-esp"]?.first == "LOW"
                }
                assertTrue(DemoCentral.canToggleTestRelay("ci-esp"))

                instrumentation.runOnMainSync {
                    DemoCentral.store.liveMode = true
                    DemoCentral.store.selectEnvironment("ci-esp")
                }
                val webState = JSONObject(request("/api/v1/state").second).getJSONObject("relayControl")
                assertEquals("LOW", webState.getString("state"))
                assertTrue(webState.getBoolean("available"))
                assertEquals(24.0, webState.getDouble("temperature"), 0.01)
                assertTrue(webState.getLong("relayAt") > 0)
                assertTrue(webState.getJSONObject("ir").getLong("receivedAt") > 0)
                assertEquals(200, request("/api/v1/action", """{"type":"toggleRelay","id":"ci-esp"}""").first)
                val command = readMqttPacket(subscriber)
                assertEquals(0x30, command.first)
                val commandTopicLength = ((command.second[0].toInt() and 255) shl 8) or
                    (command.second[1].toInt() and 255)
                assertEquals("winterhold/ci-esp/rele/set",
                    String(command.second, 2, commandTopicLength))
                assertEquals("HIGH", String(command.second, 2 + commandTopicLength,
                    command.second.size - 2 - commandTopicLength))

                val lastStateTime = DemoCentral.testRelayStates.getValue("ci-esp").second
                Thread.sleep(5)
                publishMqttTopic(publisher, relayTopic, "LOW".toByteArray())
                readMqttPacket(subscriber)
                awaitCondition { (DemoCentral.testRelayStates["ci-esp"]?.second ?: 0) > lastStateTime }
                assertTrue(DemoCentral.testCommandPending)
                assertFalse(DemoCentral.canToggleTestRelay("ci-esp"))
                publishMqttTopic(publisher, relayTopic, "HIGH".toByteArray())
                readMqttPacket(subscriber)
                awaitCondition { !DemoCentral.testCommandPending &&
                    DemoCentral.testCommandStatus == "Relé confirmado em HIGH." }
            }
        }
    }

    @Test fun servesWithPasswordSessionPersistsAndSurvivesClosingActivity() {
        // Match the one-time preparation offered by the app, without changing other apps.
        instrumentation.uiAutomation.executeShellCommand(
            "dumpsys deviceidle whitelist +${context.packageName}"
        ).use { descriptor ->
            java.io.FileInputStream(descriptor.fileDescriptor).use { it.readBytes() }
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.executeShellCommand(
                "pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS"
            ).use { descriptor ->
                java.io.FileInputStream(descriptor.fileDescriptor).use { it.readBytes() }
            }
        }
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        awaitCondition { request("/healthz").first == 200 }
        assertTrue(request("/").second.contains("Winterhold"))
        assertEquals(200, request("/api/v1/state").first)
        val initialState = JSONObject(request("/api/v1/state").second)
        assertEquals("esp", initialState.getString("mode"))
        assertFalse(initialState.has("webUsers"))
        assertTrue(initialState.getJSONObject("settings").getString("mqttSecret").isNotBlank())
        var staffId = ""
        instrumentation.runOnMainSync {
            val users = DemoCentral.webUsers!!
            val staff = users.users.first { it.username == "staff" }
            users.edit(staff.id, staff.name, staff.username, "staff", "+5511999999999")
            staffId = staff.id
        }
        val environment = """{"type":"saveEnvironment","environment":{"id":"ci-esp","name":"Laboratório","icon":"lab","doorType":"electric","guardStaffId":"$staffId","limits":{"temperatureMin":18,"temperatureMax":25,"humidityMin":30,"humidityMax":70}}}"""
        assertEquals(200, request("/api/v1/action", environment).first)
        assertEquals(400, request("/api/v1/action", environment.replace("\"temperatureMin\":18", "\"temperatureMin\":30")).first)
        publishMqttSample()
        awaitCondition {
            JSONObject(request("/api/v1/state").second).getJSONArray("samples").length() > 0
        }
        val liveState = JSONObject(request("/api/v1/action", """{"type":"mode","value":"esp"}""").second)
        assertEquals("ci-esp", liveState.getString("selectedDeviceId"))
        assertEquals("Laboratório", liveState.getJSONArray("devices").getJSONObject(0).getString("name"))
        assertEquals("lab", liveState.getJSONArray("devices").getJSONObject(0).getString("icon"))
        assertEquals(31.5, liveState.getJSONArray("samples").getJSONObject(0).getDouble("temperature"), 0.01)
        assertTrue(liveState.getJSONArray("events").getJSONObject(0).getString("title").contains("Temperatura"))
        assertEquals("ci-esp", liveState.getJSONArray("events").getJSONObject(0).getString("deviceId"))
        val demo = JSONObject(request("/api/v1/action", """{"type":"mode","value":"demo","acknowledgeRealDelivery":true}""").second)
        assertEquals(5, demo.getJSONArray("devices").length())
        assertEquals(0, demo.getJSONArray("physicalTests").length())
        assertTrue(demo.isNull("relayControl"))
        assertEquals(200, request("/api/v1/action", """{"type":"running","value":false}""").first)
        val reading = """{"type":"setDemoReading","id":"demo_servidores","temperature":30,"humidity":40}"""
        assertEquals(200, request("/api/v1/action", reading).first)
        val serverRoom = JSONObject(request("/api/v1/action", """{"type":"selectedDevice","value":"demo_servidores"}""").second)
        assertEquals(30.0, serverRoom.getJSONArray("samples").getJSONObject(0).getDouble("temperature"), 0.01)
        assertTrue(serverRoom.getJSONArray("events").getJSONObject(0).getBoolean("simulated"))
        assertEquals(200, request("/api/v1/action", """{"type":"deliverySettings","smtpHost":"smtp.example.com","smtpUser":"demo","smtpFrom":"sender@example.com","bridgeUrl":""}""").first)
        val config = JSONObject(request("/api/v1/state").second).getJSONObject("settings")
        assertEquals("smtp.example.com", config.getString("smtpHost"))
        assertFalse(config.has("smtpPassword"))
        assertEquals(200, request("/api/v1/action", """{"type":"running","value":false}""").first)
        assertEquals(200, request("/api/v1/action", """{"type":"limit","key":"temperature","value":29}""").first)
        awaitCondition {
            JSONObject(File(context.filesDir, "demo-state.json").readText()).getInt("temperatureLimit") == 29
        }
        instrumentation.runOnMainSync { activity.finish() }
        instrumentation.waitForIdleSync()
        assertEquals(200, request("/healthz").first)
        // Stop closes the listening socket and disables automatic startup.
        instrumentation.runOnMainSync { CentralService.stop(context) }
        awaitCondition { !CentralService.isEnabled(context) && runCatching { request("/healthz") }.isFailure }
        instrumentation.runOnMainSync { DemoCentral.store.humidityLimit = 75f }
        awaitCondition {
            JSONObject(File(context.filesDir, "demo-state.json").readText()).getInt("humidityLimit") == 75
        }
        val reopened = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        awaitCondition { request("/healthz").first == 200 }
        val state = JSONObject(request("/api/v1/action", """{"type":"mode","value":"esp"}""").second)
        assertEquals(29, state.getJSONObject("limits").getInt("temperature"))
        assertEquals(75, state.getJSONObject("limits").getInt("humidity"))
        assertEquals("Laboratório", state.getJSONArray("devices").getJSONObject(0).getString("name"))
        assertFalse(state.getBoolean("running"))
        assertEquals(400, request("/api/v1/action", """{"type":"limit","key":"temperature","value":900}""").first)
        instrumentation.runOnMainSync { reopened.finish() }
        // Leave enabled for the CI boot/process-recovery smoke test.
    }
}
