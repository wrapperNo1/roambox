package io.nekohasekai.sfa.autotunnel

import kotlinx.serialization.Serializable

/** How the Wi-Fi name (SSID) and access point (BSSID) are read. */
@Serializable
enum class WifiDetection { DEFAULT, LEGACY, SHIZUKU, ROOT }

/** Networks mapped to one profile. */
@Serializable
data class ProfileNetworks(
    val profileId: Long,
    val names: List<String> = emptyList(),
    val bssids: List<String> = emptyList(),
)

@Serializable
data class AutoTunnelConfig(
    val enabled: Boolean = false,
    val onWifi: Boolean = true,
    val onMobile: Boolean = true,
    val onEthernet: Boolean = true,
    /** `NO_PROFILE` means "not set": fall back to the default, then to the first profile. */
    val defaultProfileId: Long = NO_PROFILE,
    val wifiProfileId: Long = NO_PROFILE,
    val mobileProfileId: Long = NO_PROFILE,
    val ethernetProfileId: Long = NO_PROFILE,
    val trustedNetworks: List<String> = emptyList(),
    val mappings: List<ProfileNetworks> = emptyList(),
    val useWildcards: Boolean = false,
    val stopOnNoNetwork: Boolean = false,
    val stopOnCaptivePortal: Boolean = false,
    val unusableWifiAsMobile: Boolean = true,
    val wifiStopDelaySeconds: Int = 10,
    val delayOnAndroidAuto: Boolean = false,
    val startOnBoot: Boolean = false,
    /** Leave the tunnel alone while another VPN app is connected. */
    val respectOtherVpn: Boolean = false,
    val detection: WifiDetection = WifiDetection.DEFAULT,
) {
    companion object {
        const val NO_PROFILE = -1L
    }
}
