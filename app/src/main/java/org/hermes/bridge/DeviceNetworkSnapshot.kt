package org.hermes.bridge

/**
 * Privacy-minimized snapshot of the active network. This intentionally excludes
 * SSID, BSSID, IP addresses, carrier identity, and other network identifiers.
 */
internal data class DeviceNetworkSnapshot(
    val networkAvailable: Boolean,
    val capabilitiesAvailable: Boolean,
    val internetCapability: Boolean,
    val validated: Boolean,
    val captivePortal: Boolean,
    val transports: Set<String>
)

internal fun formatDeviceNetworkResult(
    requestId: String,
    snapshot: DeviceNetworkSnapshot
): String {
    val transport = when {
        !snapshot.networkAvailable -> "NONE"
        snapshot.transports.isEmpty() -> "UNKNOWN"
        else -> snapshot.transports.sorted().joinToString("+")
    }
    return buildString {
        append("ODIN_RESULT id=").append(requestId).append(" tool=DEVICE_NETWORK")
        append(" network_available=").append(snapshot.networkAvailable)
        append(" capabilities_available=").append(snapshot.capabilitiesAvailable)
        append(" internet_capability=").append(snapshot.internetCapability)
        append(" validated=").append(snapshot.validated)
        append(" captive_portal=").append(snapshot.captivePortal)
        append(" transport=").append(transport)
    }
}
