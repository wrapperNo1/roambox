package io.nekohasekai.sfa.autotunnel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoTunnelRulesTest {
    private val profiles = listOf(1L, 2L, 3L)

    private fun wifi(name: String?, bssid: String? = null) = NetworkSnapshot(NetworkType.WIFI, name, bssid)

    private fun action(config: AutoTunnelConfig, network: NetworkSnapshot) =
        AutoTunnelRules.decide(config, network, profiles).action

    private fun trusted(entries: List<String>, name: String, wildcards: Boolean = true) =
        AutoTunnelRules.isTrusted(AutoTunnelConfig(trustedNetworks = entries, useWildcards = wildcards), wifi(name))

    @Test
    fun exactNamesOnlyWithoutWildcards() {
        assertTrue(trusted(listOf("Home"), "Home", wildcards = false))
        assertFalse(trusted(listOf("Home*"), "Home-5G", wildcards = false))
        assertFalse(trusted(listOf("home"), "Home", wildcards = false))
    }

    @Test
    fun wildcards() {
        assertTrue(trusted(listOf("Home*"), "Home-5G"))
        assertTrue(trusted(listOf("Home?"), "Home1"))
        assertFalse(trusted(listOf("Home?"), "Home"))
        assertTrue(trusted(listOf("*"), "anything"))
    }

    @Test
    fun exclusions() {
        assertFalse(trusted(listOf("*", "!Guest Wi-Fi"), "Guest Wi-Fi"))
        assertFalse(trusted(listOf("*!Guest!Cafe*"), "Cafe Roma"))
        assertTrue(trusted(listOf("*!Guest!Cafe*"), "Office"))
        assertFalse(trusted(listOf("!Guest"), "Office"))
    }

    @Test
    fun escapes() {
        assertTrue(trusted(listOf("\\(5G\\) Wifi*"), "(5G) Wifi 2"))
        assertTrue(trusted(listOf("What\\?"), "What?"))
        assertFalse(trusted(listOf("What\\?"), "Whats"))
        assertTrue(trusted(listOf("a.b"), "a.b"))
        assertFalse(trusted(listOf("a.b"), "axb"))
    }

    @Test
    fun trustedBssid() {
        val config = AutoTunnelConfig(trustedNetworks = listOf("aa:bb:cc:dd:ee:ff"))
        assertEquals(TunnelAction.Stop, action(config, wifi("Any", "AA:BB:CC:DD:EE:FF")))
    }

    @Test
    fun specificityOrder() {
        val config = AutoTunnelConfig(
            useWildcards = true,
            mappings = listOf(
                ProfileNetworks(1, names = listOf("Office*")),
                ProfileNetworks(2, names = listOf("Office-5G*")),
                ProfileNetworks(3, names = listOf("Office-5G-A"), bssids = listOf("aa:bb:cc:*")),
            ),
        )
        assertEquals(TunnelAction.Start(1), action(config, wifi("Office-2G")))
        assertEquals(TunnelAction.Start(2), action(config, wifi("Office-5G-B")))
        assertEquals(TunnelAction.Start(3), action(config, wifi("Office-5G-A")))
        assertEquals(TunnelAction.Start(3), action(config, wifi("Office-2G", "aa:bb:cc:00:00:01")))
    }

    @Test
    fun excludedProfileIsSkipped() {
        val config = AutoTunnelConfig(
            useWildcards = true,
            defaultProfileId = 3,
            mappings = listOf(ProfileNetworks(1, names = listOf("*!Guest"))),
        )
        assertEquals(TunnelAction.Start(3), action(config, wifi("Guest")))
    }

    @Test
    fun tieGoesToTheHigherProfile() {
        val config = AutoTunnelConfig(
            mappings = listOf(ProfileNetworks(2, names = listOf("X")), ProfileNetworks(1, names = listOf("X"))),
        )
        assertEquals(TunnelAction.Start(1), action(config, wifi("X")))
    }

    @Test
    fun networkTypes() {
        val config = AutoTunnelConfig(defaultProfileId = 2, mobileProfileId = 3, onEthernet = false)
        assertEquals(TunnelAction.Start(3), action(config, NetworkSnapshot(NetworkType.MOBILE)))
        assertEquals(TunnelAction.Start(2), action(config, wifi("Other")))
        assertEquals(TunnelAction.Stop, action(config, NetworkSnapshot(NetworkType.ETHERNET)))
        assertEquals(TunnelAction.Keep, action(config, NetworkSnapshot(NetworkType.NONE)))
        assertEquals(TunnelAction.Stop, action(config.copy(stopOnNoNetwork = true), NetworkSnapshot(NetworkType.NONE)))
    }

    @Test
    fun deletedProfileFallsBack() {
        val config = AutoTunnelConfig(mobileProfileId = 99)
        assertEquals(TunnelAction.Start(1), action(config, NetworkSnapshot(NetworkType.MOBILE)))
    }

    @Test
    fun captivePortal() {
        val network = NetworkSnapshot(NetworkType.WIFI, "Hotel", captivePortal = true)
        assertEquals(TunnelAction.Start(1), action(AutoTunnelConfig(), network))
        assertEquals(TunnelAction.Stop, action(AutoTunnelConfig(stopOnCaptivePortal = true), network))
    }
}

class WifiStatusParserTest {
    @Test
    fun connected() {
        val output = "Wifi is enabled\nWifi is connected to \"My Net\"\n WifiInfo: SSID: \"My Net\", BSSID: aa:bb:cc:dd:ee:ff, MAC: 02:00:00:00:00:00"
        assertEquals("My Net" to "aa:bb:cc:dd:ee:ff", NetworkWatcher.parseStatus(output))
    }

    @Test
    fun disconnected() {
        assertEquals(null to null, NetworkWatcher.parseStatus("Wifi is enabled\nWifi is not connected"))
    }

    @Test
    fun anotherVpnIsLeftAloneOnlyWhenAsked() {
        val network = NetworkSnapshot(NetworkType.MOBILE, otherVpn = true)
        val respecting = AutoTunnelRules.decide(AutoTunnelConfig(respectOtherVpn = true), network, listOf(1L))
        assertEquals(Decision(TunnelAction.Keep, Reason.OTHER_VPN), respecting)
        val ignoring = AutoTunnelRules.decide(AutoTunnelConfig(), network, listOf(1L))
        assertEquals(TunnelAction.Start(1L), ignoring.action)
    }
}
