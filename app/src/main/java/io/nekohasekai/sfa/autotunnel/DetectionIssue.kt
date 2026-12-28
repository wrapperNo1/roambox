package io.nekohasekai.sfa.autotunnel

import android.Manifest
import android.content.Context
import android.location.LocationManager
import android.os.Build
import androidx.core.location.LocationManagerCompat
import com.topjohnwu.superuser.Shell
import io.nekohasekai.sfa.R
import io.nekohasekai.sfa.ktx.hasPermission
import io.nekohasekai.sfa.vendor.PackageQueryManager

/** Why the Wi-Fi name cannot be read with the chosen method. */
enum class DetectionIssue(val message: Int) {
    LOCATION_PERMISSION(R.string.auto_tunnel_issue_location_permission),
    BACKGROUND_LOCATION(R.string.auto_tunnel_issue_background_location),
    LOCATION_OFF(R.string.auto_tunnel_issue_location_off),
    SHIZUKU_UNAVAILABLE(R.string.auto_tunnel_issue_shizuku),
    ROOT_DENIED(R.string.auto_tunnel_issue_root),
    ;

    companion object {
        fun check(context: Context, method: WifiDetection): DetectionIssue? = when (method) {
            WifiDetection.DEFAULT, WifiDetection.LEGACY -> location(context)
            WifiDetection.SHIZUKU -> SHIZUKU_UNAVAILABLE.takeUnless { PackageQueryManager.isShizukuAvailable() }
            // Null means root has not been asked for yet.
            WifiDetection.ROOT -> ROOT_DENIED.takeIf { Shell.isAppGrantedRoot() == false }
        }

        private fun location(context: Context): DetectionIssue? {
            if (!context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) return LOCATION_PERMISSION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                !context.hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            ) {
                return BACKGROUND_LOCATION
            }
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            return LOCATION_OFF.takeUnless { LocationManagerCompat.isLocationEnabled(manager) }
        }
    }
}

/** True when some rule depends on the Wi-Fi name or access point. */
val AutoTunnelConfig.hasWifiRules: Boolean
    get() = trustedNetworks.isNotEmpty() || mappings.any { it.names.isNotEmpty() || it.bssids.isNotEmpty() }
