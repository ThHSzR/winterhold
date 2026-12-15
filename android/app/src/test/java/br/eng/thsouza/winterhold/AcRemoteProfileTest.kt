package br.eng.thsouza.winterhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AcRemoteProfileTest {
    @Test fun commonCommandsUseTheConfiguredProtocolAndSettingsRatherThanCapturedBytes() {
        val profile = AcRemoteProfile("GREE", model = 2, power = true, temperature = 22,
            mode = 1, fan = 3, swing = true)
        val command = profile.command("request-1")
        assertEquals("ac", command.getString("kind"))
        assertEquals("GREE", command.getString("protocol"))
        assertEquals(2, command.getInt("model"))
        assertEquals(22, command.getInt("temperature"))
        assertEquals(3, command.getInt("fan"))
        assertTrue(command.getBoolean("power"))
        assertTrue(command.getBoolean("swing"))
        assertEquals("request-1", command.getString("request_id"))
        assertFalse(command.has("value"))
        assertFalse(command.has("state"))
        assertEquals(profile, AcRemoteProfile.fromJson(profile.json()))
    }

    @Test fun configuredProfilesPersistIndependentlyForEachEnvironment() {
        val first = AcRemoteProfile("GREE", model = 2, power = true, temperature = 23)
        val second = AcRemoteProfile("DAIKIN152", temperature = 26)
        val store = DemoStore().apply {
            saveAcRemote("sala-02", first)
            saveAcRemote("sala-03", second)
            saveAcRemote("sala-02", first.copy(temperature = 21, power = false))
        }
        val restored = DemoStore().apply { restoreJson(store.savedJson()) }
        assertEquals(first.copy(temperature = 21, power = false), restored.acRemotes["sala-02"])
        assertEquals(second, restored.acRemotes["sala-03"])
        val legacy = JSONObject(store.savedJson()).put("version", 9).apply {
            remove("acRemotes"); remove("learnedIrSignals")
        }
        assertTrue(DemoStore().apply { restoreJson(legacy.toString()) }.acRemotes.isEmpty())
    }

    @Test fun invalidSettingsAndDemoConfigurationAreRejected() {
        val profile = AcRemoteProfile("GREE")
        listOf(profile.copy(protocol = "UNKNOWN"), profile.copy(protocol = "../GREE"),
            profile.copy(model = 256), profile.copy(model = -2), profile.copy(temperature = 33),
            profile.copy(mode = 5), profile.copy(fan = 7)).forEach {
            assertThrows(IllegalArgumentException::class.java) { it.command("request-1") }
        }
        val store = DemoStore().apply { liveMode = false }
        assertThrows(IllegalArgumentException::class.java) { store.saveAcRemote("sala-02", profile) }
        assertTrue(store.acRemotes.isEmpty())
    }
}
