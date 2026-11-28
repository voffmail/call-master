package space.csky.callmaster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import space.csky.callmaster.data.Endpoint
import space.csky.callmaster.data.Prefs
import space.csky.callmaster.data.isQuietAt

class SettingsLogicTest {

    @Test
    fun quietHoursAcrossMidnight() {
        val prefs = Prefs(quietEnabled = true, quietFrom = 23 * 60, quietTo = 8 * 60)
        assertTrue(isQuietAt(prefs, 23 * 60 + 30))
        assertTrue(isQuietAt(prefs, 7 * 60))
        assertFalse(isQuietAt(prefs, 12 * 60))
        assertFalse(isQuietAt(prefs, 9 * 60))
    }

    @Test
    fun quietHoursWithinDay() {
        val prefs = Prefs(quietEnabled = true, quietFrom = 13 * 60, quietTo = 15 * 60)
        assertTrue(isQuietAt(prefs, 14 * 60))
        assertFalse(isQuietAt(prefs, 15 * 60))
        assertFalse(isQuietAt(prefs, 12 * 60 + 59))
    }

    @Test
    fun quietHoursDisabled() {
        val prefs = Prefs(quietEnabled = false, quietFrom = 0, quietTo = 1439)
        assertFalse(isQuietAt(prefs, 12 * 60))
    }

    @Test
    fun endpointNormalizesHost() {
        assertEquals("192.168.1.5", Endpoint.cleanHost("http://192.168.1.5:4096"))
        assertEquals("my-pc.local", Endpoint.cleanHost(" my-pc.local "))
        assertEquals(("192.168.1.5" to 4096), Endpoint.parseAuthority("192.168.1.5:4096"))
        assertNull(Endpoint.parseAuthority("192.168.1.5:70000"))
        assertNull(Endpoint.parseAuthority(":4096"))
    }

    @Test
    fun endpointSerializationRoundTrip() {
        val original = Endpoint.create("10.0.0.2", 4096, "secret", "pc")
        val restored = Endpoint.fromJson(original.toJson())
        assertEquals(original.id, restored.id)
        assertEquals("10.0.0.2:4096", restored.authority)
        assertEquals("http://10.0.0.2:4096", restored.baseUrl)
    }
}
