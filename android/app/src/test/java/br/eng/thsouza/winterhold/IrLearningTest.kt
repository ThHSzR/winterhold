package br.eng.thsouza.winterhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class IrLearningTest {
    private val coolix = IrSignal("sala-01", "COOLIX", 24, "0xB21F08", false, 1_000L)
    private val stateSignal = IrSignal("sala-02", "DAIKIN152", 152,
        "00112233445566778899AABBCCDDEEFF102030", false, 2_000L, isState = true)

    @Test fun replayPreservesTheCapturedProtocolValueAndBitCount() {
        val command = coolix.command()
        assertEquals("COOLIX", command.getString("protocol"))
        assertEquals("0xB21F08", command.getString("value"))
        assertEquals(24, command.getInt("bits"))
        assertEquals(0, command.getInt("repeat"))
        assertFalse(command.has("state"))
    }

    @Test fun acStateRetainsLeadingZeroesAndUsesStateInsteadOfValue() {
        val command = stateSignal.command()
        assertEquals("DAIKIN152", command.getString("protocol"))
        assertEquals(stateSignal.code, command.getString("state"))
        assertEquals(152, command.getInt("bits"))
        assertFalse(command.has("value"))
        assertEquals(stateSignal, IrSignal.fromJson(stateSignal.json()))
    }

    @Test fun sixtyFourBitValuesRemainHexStringsWithoutNumericPrecisionLoss() {
        val signal = coolix.copy(protocol = "NEC", bits = 64, code = "0xFEDCBA9876543210")
        assertEquals("0xFEDCBA9876543210", signal.command().getString("value"))
        assertEquals(signal, IrSignal.fromJson(signal.json()))
    }

    @Test fun unsafeOrIncompleteCapturesCannotBeLearnedOrSent() {
        val store = DemoStore()
        val invalid = listOf(
            coolix.copy(protocol = "UNKNOWN"), coolix.copy(repeat = true),
            coolix.copy(overflow = true), coolix.copy(bits = 0), coolix.copy(bits = 16),
            coolix.copy(code = "0xNOTHEX"), coolix.copy(code = "0x1000000"),
            coolix.copy(deviceId = "sala/another"), coolix.copy(receivedAt = -1L),
            stateSignal.copy(code = "0011"), stateSignal.copy(code = "0x" + stateSignal.code),
            stateSignal.copy(bits = 151), stateSignal.copy(code = stateSignal.code + "ZZ")
        )
        invalid.forEach { signal ->
            assertNotNull(signal.toString(), signal.replayProblem)
            assertThrows(IllegalArgumentException::class.java) { signal.command() }
            assertThrows(IllegalArgumentException::class.java) { store.learnIr(signal) }
        }
        assertTrue(store.learnedIrSignals.isEmpty())
    }

    @Test fun savedSignalsSurviveRestartAndReplacementIsScopedToOneDevice() {
        val store = DemoStore()
        store.learnIr(coolix)
        store.learnIr(stateSignal)
        val replacement = coolix.copy(code = "0xB27BE0", receivedAt = 3_000L)
        store.learnIr(replacement)
        val restored = DemoStore().apply { restoreJson(store.savedJson()) }
        assertEquals(mapOf(replacement.deviceId to replacement, stateSignal.deviceId to stateSignal),
            restored.learnedIrSignals.toMap())
        assertEquals(replacement.command().toString(), restored.learnedIrSignals.getValue("sala-01").command().toString())
    }

    @Test fun demoCannotLearnAndOldSnapshotsMigrateWithoutInventingASignal() {
        val store = DemoStore()
        store.liveMode = false
        assertThrows(IllegalArgumentException::class.java) { store.learnIr(coolix) }
        val legacy = JSONObject(store.savedJson()).put("version", 9).apply { remove("learnedIrSignals") }
        assertTrue(DemoStore().apply { restoreJson(legacy.toString()) }.learnedIrSignals.isEmpty())
    }

    @Test fun invalidSavedSignalDoesNotReplaceCurrentState() {
        val store = DemoStore().apply { learnIr(coolix) }
        val before = store.savedJson()
        val corrupt = JSONObject(before).apply {
            getJSONArray("learnedIrSignals").getJSONObject(0).put("protocol", "UNKNOWN")
        }
        assertThrows(IllegalArgumentException::class.java) { store.restoreJson(corrupt.toString()) }
        assertEquals(before, store.savedJson())
    }

    @Test fun deletingAnEnvironmentAlsoDeletesItsLearnedSignal() {
        val store = DemoStore().apply {
            saveEnvironment(EnvironmentProfile("sala-02", "Sala 02"))
            learnIr(stateSignal)
        }
        store.removeEnvironment("sala-02")
        assertFalse(store.learnedIrSignals.containsKey("sala-02"))
    }
}
