package org.hermes.bridge

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceNetworkSnapshotTest {
    @Test
    fun formatsUnavailableNetworkWithoutInventingConnectivity() {
        val result = formatDeviceNetworkResult(
            "network-1",
            DeviceNetworkSnapshot(
                networkAvailable = false,
                capabilitiesAvailable = false,
                internetCapability = false,
                validated = false,
                captivePortal = false,
                transports = emptySet()
            )
        )
        assertEquals(
            "ODIN_RESULT id=network-1 tool=DEVICE_NETWORK network_available=false " +
                "capabilities_available=false internet_capability=false validated=false " +
                "captive_portal=false transport=NONE",
            result
        )
    }

    @Test
    fun formatsValidatedWifiAndVpnAsCoarseTransportOnly() {
        val result = formatDeviceNetworkResult(
            "network-2",
            DeviceNetworkSnapshot(
                networkAvailable = true,
                capabilitiesAvailable = true,
                internetCapability = true,
                validated = true,
                captivePortal = false,
                transports = setOf("WIFI", "VPN")
            )
        )
        assertEquals(
            "ODIN_RESULT id=network-2 tool=DEVICE_NETWORK network_available=true " +
                "capabilities_available=true internet_capability=true validated=true " +
                "captive_portal=false transport=VPN+WIFI",
            result
        )
    }

    @Test
    fun distinguishesCaptivePortalFromValidatedInternet() {
        val result = formatDeviceNetworkResult(
            "network-3",
            DeviceNetworkSnapshot(
                networkAvailable = true,
                capabilitiesAvailable = true,
                internetCapability = true,
                validated = false,
                captivePortal = true,
                transports = setOf("WIFI")
            )
        )
        assert(result.contains("validated=false"))
        assert(result.contains("captive_portal=true"))
    }
}
