package br.eng.thsouza.winterhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DemoStoreTest {
    @Test fun staleHighPresenceDoesNotKeepAnEmptyRoomOn() {
        val guard = AcPresenceGuard()
        val room = "sala-02"
        guard.updateActiveRooms(setOf(room), 100_000L, mapOf(room to (true to 0L)))
        assertEquals(setOf(room), guard.updateActiveRooms(setOf(room), 400_000L, emptyMap()))
    }

    @Test fun collectionPointsCanBeAddedAndRemovedWithoutRemovingTestPoint() {
        val store = DemoStore().apply { liveMode = true }
        val testPoint = EnvironmentProfile(
            EnvironmentProfile.TEST_POINT_ID, "Ponto de testes", "lab",
            isTestPoint = true
        )
        store.saveEnvironment(testPoint)
        store.saveEnvironment(EnvironmentProfile("sala-02", "Sala 02", "classroom"))

        assertEquals(2, store.environments.size)
        store.removeEnvironment("sala-02")
        assertFalse(store.environments.containsKey("sala-02"))
        assertThrows(IllegalArgumentException::class.java) {
            store.removeEnvironment(EnvironmentProfile.TEST_POINT_ID)
        }
    }

    @Test fun estimatedDoorStatePersistsWithItsUpdateTime() {
        val store = DemoStore().apply {
            liveMode = true
            saveEnvironment(EnvironmentProfile("sala-02", "Sala 02", doorType = "electric",
                guardStaffId = "staff-01", doorState = "open", doorStateAt = 123_456L))
        }

        val restored = DemoStore().apply { restoreJson(store.savedJson()) }
        val room = restored.environments.getValue("sala-02")
        assertEquals("open", room.doorState)
        assertEquals(123_456L, room.doorStateAt)

        val legacyState = JSONObject(store.savedJson()).put("version", 6).apply {
            getJSONArray("environments").getJSONObject(0).apply {
                remove("doorState")
                remove("doorStateAt")
            }
        }
        val migrated = DemoStore().apply { restoreJson(legacyState.toString()) }
        assertEquals("closed", migrated.environments.getValue("sala-02").doorState)
        assertEquals(0L, migrated.environments.getValue("sala-02").doorStateAt)
    }

    @Test fun roomAccessLogPersistsActorActionAndResult() {
        val store = DemoStore()
        val entry = DoorAccessLogEntry(
            deviceId = "sala-02", roomName = "Sala 02", time = 123_456L,
            actorId = "staff-01", actorName = "Vigia", actorRole = "staff",
            action = "open", method = "whatsapp", status = "pending",
            detail = "Solicitação de abertura ao staff."
        )
        store.addDoorAccessLog(entry)
        store.updateDoorAccessLog(entry.id, "completed", "Solicitação enviada ao staff.")

        val restored = DemoStore().apply { restoreJson(store.savedJson()) }
        assertEquals(entry.copy(status = "completed", detail = "Solicitação enviada ao staff."),
            restored.doorAccessLogs.single())

        val legacy = JSONObject(store.savedJson()).put("version", 8).apply { remove("doorAccessLogs") }
        assertTrue(DemoStore().apply { restoreJson(legacy.toString()) }.doorAccessLogs.isEmpty())
    }

    @Test fun weeklyAcSchedulesValidateAndPersistForTheirRoom() {
        val store = DemoStore().apply {
            liveMode = true
            saveEnvironment(EnvironmentProfile("sala-02", "Sala 02"))
            saveEnvironment(EnvironmentProfile("sala-03", "Sala 03"))
        }
        val schedule = AcSchedule("sexta-16", "sala-02", setOf(5), "16:00", "18:00")
        val overlapping = AcSchedule("sexta-17", "sala-02", setOf(5), "17:00", "19:00")
        val adjacent = AcSchedule("sexta-18", "sala-02", setOf(5), "18:00", "20:00")
        val otherRoom = overlapping.copy(id = "sala-03-17", deviceId = "sala-03")
        store.saveSchedule(schedule)
        store.saveSchedule(adjacent)
        store.saveSchedule(otherRoom)
        assertThrows(IllegalArgumentException::class.java) { store.saveSchedule(overlapping) }
        assertThrows(IllegalArgumentException::class.java) {
            store.saveSchedule(schedule.copy(id = "domingo", days = setOf(7)))
        }

        val restored = DemoStore().apply { restoreJson(store.savedJson()) }
        assertEquals(listOf(schedule, adjacent, otherRoom), restored.acSchedules.toList())
        assertEquals(setOf("sexta-16", "sala-03-17"),
            restored.activeSchedulesAt(5, 17 * 60).map { it.id }.toSet())
        assertEquals(setOf("sexta-18"), restored.activeSchedulesAt(5, 19 * 60).map { it.id }.toSet())
        assertTrue(restored.activeSchedulesAt(5, 20 * 60).isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            store.saveSchedule(schedule.copy(id = "invalid-hour", start = "18:00", end = "16:00"))
        }
    }

    @Test fun legacySchedulesDropSundayAndConflictingWeekdaysDuringMigration() {
        val store = DemoStore().apply {
            liveMode = true
            saveEnvironment(EnvironmentProfile("sala-02", "Sala 02"))
        }
        val root = JSONObject(store.savedJson()).put("version", 7)
        root.put("acSchedules", org.json.JSONArray().apply {
            put(JSONObject().put("id", "first").put("deviceId", "sala-02")
                .put("days", org.json.JSONArray(listOf(5, 7))).put("start", "16:00").put("end", "18:00"))
            put(JSONObject().put("id", "second").put("deviceId", "sala-02")
                .put("days", org.json.JSONArray(listOf(5, 6, 7))).put("start", "17:00").put("end", "19:00"))
            put(JSONObject().put("id", "sunday-only").put("deviceId", "sala-02")
                .put("days", org.json.JSONArray(listOf(7))).put("start", "10:00").put("end", "11:00"))
        })

        val restored = DemoStore().apply { restoreJson(root.toString()) }
        assertEquals(listOf("first", "second"), restored.acSchedules.map { it.id })
        assertEquals(setOf(5), restored.acSchedules[0].days)
        assertEquals(setOf(6), restored.acSchedules[1].days)
        assertTrue(restored.scheduleMigrationNotice.isNotBlank())
    }

    @Test fun presenceGuardStartsAtScheduleTimeAndShutsOffOnceAfterEmptyWindow() {
        val guard = AcPresenceGuard()
        val room = "sala-02"
        assertTrue(guard.updateActiveRooms(setOf(room), 0L, emptyMap()).isEmpty())
        guard.observePresence(room, detected = true, receivedAt = 60_000L)
        assertTrue(guard.updateActiveRooms(setOf(room), 299_999L, emptyMap()).isEmpty())
        assertTrue(guard.updateActiveRooms(setOf(room), 300_000L, emptyMap()).isEmpty())

        assertTrue(guard.updateActiveRooms(setOf(room), 1_200_000L, emptyMap()).isEmpty())
        assertEquals(setOf(room), guard.updateActiveRooms(setOf(room), 1_500_000L, emptyMap()))
        assertTrue(guard.updateActiveRooms(setOf(room), 1_800_000L, emptyMap()).isEmpty())

        assertTrue(guard.updateActiveRooms(emptySet(), 1_900_000L, emptyMap()).isEmpty())
        assertTrue(guard.updateActiveRooms(setOf(room), 2_000_000L, emptyMap()).isEmpty())
    }

    @Test fun presenceAlreadyDetectedAtScheduleStartCountsForTheFirstWindow() {
        val guard = AcPresenceGuard()
        val room = "sala-02"
        assertTrue(guard.updateActiveRooms(setOf(room), 0L, mapOf(room to (true to 0L))).isEmpty())
        assertTrue(guard.updateActiveRooms(setOf(room), 300_000L, emptyMap()).isEmpty())
    }

    @Test fun acknowledgingAndRestartingDoesNotRearmTheSameDemoViolation() {
        val store = DemoStore().apply { liveMode = false }
        val profile = store.demoEnvironments.getValue("demo_sala01")
        store.setDemoReading(profile.deviceId, 30f, 50f, 220f).forEach { store.resolveAlert(it.id) }
        val restored = DemoStore().apply { restoreJson(store.savedJson()); liveMode = false }
        assertTrue(restored.setDemoReading(profile.deviceId, 31f, 50f, 220f).isEmpty())
        assertEquals(1, restored.setDemoReading(profile.deviceId, 22f, 50f, 220f).size)
        assertEquals(1, restored.setDemoReading(profile.deviceId, 30f, 50f, 220f).size)
    }
    @Test fun demoTransitionsAreIndependentDeduplicatedAndRecoverable() {
        val store = DemoStore().apply { liveMode = false }
        store.demoEnvironments.values.toList().forEach { profile ->
            val id = profile.deviceId
            val humidity = (profile.humidityMin + profile.humidityMax) / 2
            val voltage = (profile.voltageMin + profile.voltageMax) / 2
            val temperature = (profile.temperatureMin + profile.temperatureMax) / 2
            store.setDemoReading(id, temperature, humidity, voltage)
            val first = store.setDemoReading(id, profile.temperatureMax + 1, humidity, voltage)
            assertEquals(1, first.size)
            assertTrue(first.single().simulated)
            assertEquals(id, first.single().deviceId)
            assertTrue(store.setDemoReading(id, profile.temperatureMax + 2, humidity, voltage).isEmpty())
            store.resolveAlert(first.single().id)
            assertTrue(store.setDemoReading(id, profile.temperatureMax + 3, humidity, voltage).isEmpty())
            val normal = store.setDemoReading(id, temperature, humidity, voltage)
            assertEquals(1, normal.size)
            assertTrue(normal.single().title.contains("normalizada"))
            assertTrue(normal.single().simulated)
            assertEquals(1, store.setDemoReading(id, profile.temperatureMin - 1, humidity, voltage).size)
            assertEquals(1, store.setDemoReading(id, profile.temperatureMax + 1, humidity, voltage).size)
        }
        val restored = DemoStore().apply { restoreJson(store.savedJson()); liveMode = false }
        restored.demoEnvironments.values.forEach { p ->
            assertTrue(restored.setDemoReading(p.deviceId, p.temperatureMax + 2,
                (p.humidityMin + p.humidityMax) / 2, (p.voltageMin + p.voltageMax) / 2).isEmpty())
        }
    }
    @Test fun automaticReadingsEvaluateEachEnvironmentWithoutRepeating() {
        val store = DemoStore().apply { liveMode = false; simulationRunning = true }
        store.demoEnvironments.values.toList().forEach { p ->
            store.saveDemoEnvironment(p.copy(temperatureMax = 21f, temperatureMin = 10f))
        }
        store.advance()
        assertEquals(5, store.events.count { !it.resolved && it.metric == Metric.TEMPERATURE })
        val count = store.events.size
        store.advance()
        assertEquals(count, store.events.size)
    }
    @Test fun favoritesAndRecipientsPersistWhileDemoResetsOnRestart() {
        val original = DemoStore()
        original.saveEnvironment(EnvironmentProfile("lab-01", "Laboratório", favorite = true))
        val recipient = original.contacts.first().copy(phone = "+5511999999999", email = "alertas@example.com")
        original.updateContact(recipient)
        original.simulationRunning = true
        original.liveMode = false
        val restored = DemoStore().apply { restoreJson(original.savedJson()) }
        assertTrue(restored.environments.getValue("lab-01").favorite)
        assertEquals(recipient, restored.contacts.first())
        assertFalse(restored.simulationRunning)
        assertTrue(restored.liveMode)
        assertThrows(IllegalArgumentException::class.java) {
            restored.updateContact(recipient.copy(phone = "11999999999"))
        }
    }

    @Test fun profilesKeepIndependentMinimumMaximumAlertsAndHistory() {
        val store = DemoStore()
        store.saveEnvironment(EnvironmentProfile("lab-01", "Laboratório", "lab",
            temperatureMin = 20f, temperatureMax = 25f))
        store.saveEnvironment(EnvironmentProfile("sala-02", "Sala de aula", "classroom",
            temperatureMin = 18f, temperatureMax = 30f))
        store.liveMode = true
        store.ingest(Reading(1_000, 27f, 50f, 220f, "lab-01"))
        store.ingest(Reading(2_000, 27f, 50f, 220f, "sala-02"))
        assertEquals(1, store.events.count { !it.simulated && it.title.contains("acima do máximo") })
        assertEquals("lab-01", store.events.first().deviceId)
        store.selectedDeviceId = "sala-02"
        assertEquals(1, store.visibleReadings.size)
        assertEquals(2_000L, store.latest.time)
        store.ingest(Reading(3_000, 16f, 50f, 220f, "sala-02"))
        assertEquals("sala-02", store.events.first().deviceId)
        assertTrue(store.events.first().title.contains("abaixo do mínimo"))
        store.ingest(Reading(4_000, 23f, 50f, 220f, "lab-01"))
        assertTrue(store.events.any { it.deviceId == "lab-01" && it.title.contains("normalizada") })
        assertTrue(store.events.any { it.deviceId == "sala-02" && !it.resolved && it.title.contains("abaixo") })
        val restored = DemoStore().apply { restoreJson(store.savedJson()) }
        assertEquals(store.environments.toMap(), restored.environments.toMap())
        assertEquals(store.liveReadings.toList(), restored.liveReadings.toList())
        assertEquals(store.events.toList(), restored.events.toList())
        assertEquals("sala-02", restored.selectedDeviceId)
    }

    @Test fun profileUpdatesRejectInvalidBoundsWithoutChangingSavedEnvironment() {
        val store = DemoStore()
        val valid = EnvironmentProfile("sala-01", "Sala 01")
        store.saveEnvironment(valid)
        assertThrows(IllegalArgumentException::class.java) {
            store.saveEnvironment(valid.copy(temperatureMin = 28f, temperatureMax = 26f))
        }
        assertEquals(valid.copy(isTestPoint = true), store.environments["sala-01"])
        assertThrows(IllegalArgumentException::class.java) {
            store.saveEnvironment(valid.copy(icon = "<script>"))
        }
    }

    @Test fun versionTwoStateMigratesExistingEspToEnvironment() {
        val original = DemoStore().apply { temperatureLimit = 29f; ingest(Reading(1_000, 24f, 50f, 220f, "antigo")) }
        val old = JSONObject(original.savedJson()).put("version", 2).apply { remove("environments") }.toString()
        val restored = DemoStore().apply { restoreJson(old) }
        assertEquals("antigo", restored.environments["antigo"]?.name)
        assertEquals(29f, restored.environments.getValue("antigo").temperatureMax, .001f)
        assertEquals(original.liveReadings.toList(), restored.liveReadings.toList())
    }
    @Test fun acceptsFirmwarePayloadAndTracksRealEventsSeparately() {
        val payload = """{"device_id":"sala-01","timestamp":null,"temperatura_c":28.2,"umidade_pct":null,"tensao_rms_v":null}"""
        val first = EspTelemetry.decode("winterhold/sala-01/leituras", payload.toByteArray(), 1_000)
        val store = DemoStore().apply { liveMode = true; ingest(first) }
        assertEquals("sala-01", store.selectedDeviceId)
        assertEquals(28.2f, store.latest.temperature!!, 0.001f)
        assertNull(store.latest.voltage)
        assertTrue(store.events.first().title.contains("Temperatura"))
        assertFalse(store.events.first().simulated)
        store.ingest(first.copy(time = 2_000, temperature = 23f))
        assertTrue(store.events.any { it.title.contains("normalizada") })
        store.heartbeat(20_000)
        assertFalse(store.deviceOnline)
        assertTrue(store.events.first().title.contains("sem comunicação"))
        val restored = DemoStore().apply { restoreJson(store.savedJson()) }
        assertEquals(store.liveReadings.toList(), restored.liveReadings.toList())
        assertEquals(store.events.toList(), restored.events.toList())
        assertTrue(restored.liveMode)
    }

    @Test fun rejectsMismatchedOrInvalidFirmwareSamples() {
        val topic = "winterhold/sala-01/leituras"
        fun decode(json: String) = EspTelemetry.decode(topic, json.toByteArray())
        assertThrows(IllegalArgumentException::class.java) {
            decode("""{"device_id":"outro","temperatura_c":20,"umidade_pct":50,"tensao_rms_v":220}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            decode("""{"device_id":"sala-01","temperatura_c":99,"umidade_pct":50,"tensao_rms_v":220}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            decode("""{"device_id":"sala-01","temperatura_c":null,"umidade_pct":null,"tensao_rms_v":null}""")
        }
    }
    @Test fun restoresSharedSettingsHistoryContactsAndAlerts() {
        val original = DemoStore().apply {
            temperatureLimit = 30f
            humidityLimit = 80f
            simulationRunning = false
            liveMode = false
            simulateDisconnection()
            simulateAlert(Metric.VOLTAGE)
            resolveAlert(events.first().id)
            addContact("Laboratório", "Pesquisa")
            updateContact(contacts.last().copy(active = false, channels = setOf(Channel.EMAIL)))
            enabledChannels.clear()
            enabledChannels.add(Channel.EMAIL)
        }
        val restored = DemoStore().apply { restoreJson(original.savedJson()) }
        assertEquals(original.readings.toList(), restored.readings.toList())
        assertEquals(original.events.toList(), restored.events.toList())
        assertEquals(original.contacts.toList(), restored.contacts.toList())
        assertFalse(restored.simulationRunning)
        assertFalse(restored.offlineDemo)
        restored.advance()
        assertEquals(original.readings.toList(), restored.readings.toList())
    }

    @Test fun demoResetsOffOnStartupAndKeepsBoundedHistory() {
        val original = DemoStore().apply { simulationRunning = true; liveMode = false }
        repeat(80) { original.advance() }
        val restored = DemoStore().apply { restoreJson(original.savedJson()) }
        assertFalse(restored.simulationRunning)
        assertTrue(restored.liveMode)
        restored.advance()
        assertEquals(original.readings.toList(), restored.readings.toList())
        assertEquals(300, restored.readings.size)
        assertEquals(5, restored.demoEnvironments.size)
        assertEquals(60, restored.readings.count { it.deviceId == "demo_sala01" })
    }

    @Test fun invalidStateDoesNotPartiallyReplaceLiveData() {
        val store = DemoStore()
        val before = store.savedJson()
        val invalid = JSONObject(before).put("temperatureLimit", 900).toString()
        assertThrows(IllegalArgumentException::class.java) { store.restoreJson(invalid) }
        assertEquals(before, store.savedJson())
        assertThrows(IllegalArgumentException::class.java) {
            store.restoreJson(JSONObject(before).put("version", 999).toString())
        }
        assertEquals(before, store.savedJson())
    }

    @Test fun persistedEventsAreBoundedAndRemainDemoEvents() {
        val store = DemoStore().apply { liveMode = false }
        repeat(510) { store.simulateAlert(Metric.TEMPERATURE) }
        val restored = DemoStore().apply { restoreJson(store.savedJson()) }
        assertEquals(500, restored.events.size)
        assertTrue(restored.events.all { it.simulated })
    }
    @Test fun fiveDemoRoomsKeepIndependentReadingsAndAlerts() {
        val store = DemoStore().apply { liveMode = false }
        assertEquals(5, store.demoEnvironments.size)
        store.selectEnvironment("demo_servidores")
        val events = store.setDemoReading("demo_servidores", 30f, 40f, 220f)
        assertEquals(1, events.size)
        assertTrue(events.single().simulated)
        assertEquals("demo_servidores", store.latest.deviceId)
        store.selectEnvironment("demo_sala01")
        assertNotEquals(30f, store.latest.temperature)
        assertThrows(IllegalArgumentException::class.java) { store.saveDemoEnvironment(EnvironmentProfile("new", "New")) }
        val restored = DemoStore().apply { restoreJson(store.savedJson()); liveMode = false }
        assertEquals("demo_sala01", restored.selectedDemoId)
        restored.selectEnvironment("demo_servidores")
        assertEquals(30f, restored.latest.temperature!!, 0.01f)
    }
}
