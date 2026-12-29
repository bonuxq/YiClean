package com.bonux.yihome.cloud

data class RawWifiAp(
    val ssid: String,
    val frequencyMhz: Int,
    val rssiDbm: Int,
    val capabilities: String
)

data class WifiNetworkItem(
    val ssid: String,
    val has24Ghz: Boolean,
    val has5Ghz: Boolean,
    val rssiDbm: Int,
    val isSecured: Boolean,
    val isCurrent: Boolean = false
) {
    val is5GhzOnly: Boolean get() = !has24Ghz && has5Ghz

    /** 1..4 signal bars derived from RSSI dBm */
    val signalBars: Int
        get() = when {
            rssiDbm >= -55 -> 4
            rssiDbm >= -67 -> 3
            rssiDbm >= -78 -> 2
            else -> 1
        }
}

object WifiScanAggregator {
    fun aggregate(rawList: List<RawWifiAp>, currentSsid: String? = null): List<WifiNetworkItem> {
        val grouped = LinkedHashMap<String, MutableList<RawWifiAp>>()
        for (ap in rawList) {
            val clean = ap.ssid.trim()
            if (clean.isEmpty()) continue
            grouped.getOrPut(clean) { mutableListOf() }.add(ap)
        }
        val normalizedCurrent = currentSsid?.trim()?.takeIf { it.isNotEmpty() }

        return grouped.map { (ssid, entries) ->
            val has24 = entries.any { it.frequencyMhz in 2400..2500 }
            val has5 = entries.any { it.frequencyMhz >= 4900 }
            val bestRssi = entries.maxOf { it.rssiDbm }
            val secured = entries.any { ap ->
                val cap = ap.capabilities.uppercase()
                cap.contains("WPA") || cap.contains("WEP") || cap.contains("PSK") ||
                    cap.contains("SAE") || cap.contains("EAP") || cap.contains("RSN")
            }
            WifiNetworkItem(
                ssid = ssid,
                has24Ghz = has24 || !has5,
                has5Ghz = has5,
                rssiDbm = bestRssi,
                isSecured = secured,
                isCurrent = normalizedCurrent != null && ssid == normalizedCurrent
            )
        }.sortedWith(
            compareByDescending<WifiNetworkItem> { it.isCurrent && it.has24Ghz }
                .thenByDescending { it.has24Ghz }
                .thenByDescending { it.isCurrent }
                .thenByDescending { it.rssiDbm }
                .thenBy { it.ssid.lowercase() }
        )
    }
}
