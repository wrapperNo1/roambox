package io.nekohasekai.sfa.autotunnel

import io.nekohasekai.sfa.autotunnel.AutoTunnelConfig.Companion.NO_PROFILE

enum class NetworkType { NONE, ETHERNET, WIFI, MOBILE }

data class NetworkSnapshot(
    val type: NetworkType,
    val ssid: String? = null,
    val bssid: String? = null,
    val captivePortal: Boolean = false,
    /** Another app's VPN is connected. */
    val otherVpn: Boolean = false,
)

sealed interface TunnelAction {
    data class Start(val profileId: Long) : TunnelAction

    data object Stop : TunnelAction

    data object Keep : TunnelAction
}

enum class Reason {
    OTHER_VPN,
    NO_NETWORK,
    NETWORK_TYPE_OFF,
    NETWORK_TYPE_PROFILE,
    CAPTIVE_PORTAL,
    TRUSTED_WIFI,
    BSSID_EXACT,
    NAME_EXACT,
    BSSID_WILDCARD,
    NAME_WILDCARD,
    NO_PROFILE_AVAILABLE,
}

data class Decision(val action: TunnelAction, val reason: Reason)

object AutoTunnelRules {
    /** [profiles] are the existing profile ids, in the order shown in the app. */
    fun decide(config: AutoTunnelConfig, network: NetworkSnapshot, profiles: List<Long>): Decision =
        if (config.respectOtherVpn && network.otherVpn) {
            Decision(TunnelAction.Keep, Reason.OTHER_VPN)
        } else {
            forNetwork(config, network, profiles)
        }

    private fun forNetwork(config: AutoTunnelConfig, network: NetworkSnapshot, profiles: List<Long>): Decision = when (network.type) {
        NetworkType.NONE ->
            Decision(if (config.stopOnNoNetwork) TunnelAction.Stop else TunnelAction.Keep, Reason.NO_NETWORK)

        NetworkType.ETHERNET -> byType(config, config.onEthernet, config.ethernetProfileId, profiles)
        NetworkType.MOBILE -> byType(config, config.onMobile, config.mobileProfileId, profiles)
        NetworkType.WIFI -> wifi(config, network, profiles)
    }

    private fun byType(config: AutoTunnelConfig, on: Boolean, preferred: Long, profiles: List<Long>): Decision {
        if (!on) return Decision(TunnelAction.Stop, Reason.NETWORK_TYPE_OFF)
        val profileId = listOf(preferred, config.defaultProfileId).firstOrNull { it in profiles }
            ?: profiles.firstOrNull()
            ?: NO_PROFILE
        return if (profileId == NO_PROFILE) {
            Decision(TunnelAction.Keep, Reason.NO_PROFILE_AVAILABLE)
        } else {
            Decision(TunnelAction.Start(profileId), Reason.NETWORK_TYPE_PROFILE)
        }
    }

    private fun wifi(config: AutoTunnelConfig, network: NetworkSnapshot, profiles: List<Long>): Decision {
        if (network.captivePortal && config.stopOnCaptivePortal) {
            return Decision(TunnelAction.Stop, Reason.CAPTIVE_PORTAL)
        }
        if (!config.onWifi) return Decision(TunnelAction.Stop, Reason.NETWORK_TYPE_OFF)
        if (isTrusted(config, network)) return Decision(TunnelAction.Stop, Reason.TRUSTED_WIFI)
        return mapped(config, network, profiles) ?: byType(config, true, config.wifiProfileId, profiles)
    }

    fun isTrusted(config: AutoTunnelConfig, network: NetworkSnapshot): Boolean {
        val (bssidEntries, nameEntries) = config.trustedNetworks.partition(WifiPattern::looksLikeBssid)
        val name = network.ssid?.let { WifiPattern.evaluate(nameEntries, it, config.useWildcards) }
        val bssid = network.bssid?.let { WifiPattern.evaluate(bssidEntries, it, config.useWildcards, ignoreCase = true) }
        if (name?.excluded == true || bssid?.excluded == true) return false
        return name?.matched == true || bssid?.matched == true
    }

    private class Candidate(val profileId: Long, val rank: Int, val length: Int, val reason: Reason)

    /** Most specific rule wins: exact BSSID, exact name, BSSID wildcard, name wildcard; then the longest pattern. */
    private fun mapped(config: AutoTunnelConfig, network: NetworkSnapshot, profiles: List<Long>): Decision? {
        val candidates = profiles.mapNotNull { id ->
            val mapping = config.mappings.firstOrNull { it.profileId == id } ?: return@mapNotNull null
            val bssid = network.bssid?.let { WifiPattern.evaluate(mapping.bssids, it, config.useWildcards, ignoreCase = true) }
            val name = network.ssid?.let { WifiPattern.evaluate(mapping.names, it, config.useWildcards) }
            if (bssid?.excluded == true || name?.excluded == true) return@mapNotNull null
            val exactBssid = network.bssid != null && mapping.bssids.any { it.equals(network.bssid, ignoreCase = true) }
            val exactName = network.ssid != null && mapping.names.contains(network.ssid)
            when {
                exactBssid -> Candidate(id, 0, 0, Reason.BSSID_EXACT)
                exactName -> Candidate(id, 1, 0, Reason.NAME_EXACT)
                bssid?.matched == true -> Candidate(id, 2, bssid.length, Reason.BSSID_WILDCARD)
                name?.matched == true -> Candidate(id, 3, name.length, Reason.NAME_WILDCARD)
                else -> null
            }
        }
        // minWith keeps the first of equals, so the profile listed higher wins a tie.
        val best = candidates.minWithOrNull(compareBy<Candidate> { it.rank }.thenByDescending { it.length }) ?: return null
        return Decision(TunnelAction.Start(best.profileId), best.reason)
    }
}
