package tv.cleanyour.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.cleanyour.core.discovery.DiscoverySource
import tv.cleanyour.core.discovery.FoundTv
import tv.cleanyour.core.discovery.ServiceRef

class WearOsReadOnlyTest {
    private fun device(host: String, sources: Set<DiscoverySource>, open: Boolean? = null,
        tls: ServiceRef? = null) = FoundTv(host, null, null, sources, open, null, tls, 0L)

    @Test fun validatesWirelessPortAndPairingCode() {
        assertEquals(37123, WearOsWireless.port("37123"))
        assertEquals(null, WearOsWireless.port("5555"))
        assertEquals(null, WearOsWireless.port("65536"))
        assertEquals(null, WearOsWireless.port("1;2"))
        assertTrue(WearOsWireless.validCode("012345"))
        assertFalse(WearOsWireless.validCode("12345"))
        assertFalse(WearOsWireless.validCode("12345a"))
    }

    @Test fun confirmsWatchOnlyFromExactFeature() {
        assertTrue(WearOsReadOnly.featureOfWatch("feature:android.hardware.type.watch\r\nfeature:android.hardware.bluetooth"))
        assertFalse(WearOsReadOnly.featureOfWatch("feature:android.hardware.type.watch.fake"))
        assertFalse(WearOsReadOnly.featureOfWatch("feature:android.software.leanback"))
    }

    @Test fun discoversClassicAndTlsWithoutCallingThemWatches() {
        val classic = device("192.168.1.10", setOf(DiscoverySource.ADB_MDNS), true)
        val tls = device("192.168.1.11", setOf(DiscoverySource.ADB_TLS_CONNECT), false,
            ServiceRef("adb", "192.168.1.11", 37001))
        val tv = device("192.168.1.12", setOf(DiscoverySource.ADB_MDNS, DiscoverySource.ANDROID_TV_REMOTE), true)
        val external = device("8.8.8.8", setOf(DiscoverySource.ADB_MDNS), true)
        val cast = device("192.168.1.13", setOf(DiscoverySource.GOOGLE_CAST))
        val candidates = WearOsReadOnly.candidates(listOf(classic, tls, tv, external, cast, classic))
        assertEquals(listOf("192.168.1.10", "192.168.1.11"), candidates.map { it.host })
        assertTrue(candidates[0].classic)
        assertFalse(candidates[0].tls)
        assertFalse(candidates[1].classic)
        assertTrue(candidates[1].tls)
    }

    @Test fun capsDiscoveryAndRejectsInvalidAddresses() {
        assertEquals(12, WearOsReadOnly.candidates((1..20).map {
            device("192.168.1.$it", setOf(DiscoverySource.ADB_MDNS), true)
        }).size)
        assertFalse(WearOsReadOnly.localIpv4("192.168.1.999"))
        assertFalse(WearOsReadOnly.localIpv4("192.168.1.+1"))
        assertFalse(WearOsReadOnly.localIpv4("192.168.1.001"))
        assertFalse(WearOsReadOnly.localIpv4("192.168.1.2;reboot"))
        assertFalse(WearOsReadOnly.localIpv4("172.32.0.1"))
        assertTrue(WearOsReadOnly.localIpv4("172.31.0.1"))
    }
}
