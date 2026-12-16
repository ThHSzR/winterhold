package br.eng.thsouza.winterhold

import org.junit.Assert.*
import org.junit.Test

class MqttDiscoveryIdentityTest {
    @Test fun discoveryUsesABoundedStableFingerprintAndSeparatesCentrals() {
        val name = MqttDiscoveryIdentity.service("test-only-mqtt-key")
        assertEquals("wh-15fe05538d0e", name)
        assertTrue(name.matches(Regex("wh-[0-9a-f]{12}")))
        assertEquals(15, name.length)
        assertNotEquals(name, MqttDiscoveryIdentity.service("another-test-only-key"))
        assertFalse(name.contains("test-only"))
    }
}
