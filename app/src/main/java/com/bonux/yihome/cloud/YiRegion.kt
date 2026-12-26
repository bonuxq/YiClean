package com.bonux.yihome.cloud

import androidx.annotation.StringRes
import com.bonux.yihome.R

enum class YiRegion(
    val code: String,
    val displayName: String,
    @param:StringRes val displayNameRes: Int,
    val baseUrl: String,
    val countryCode: String,
    val isChina: Boolean = false
) {
    EUROPE(
        code = "EU",
        displayName = "Europe",
        displayNameRes = R.string.region_europe,
        baseUrl = "https://gw-eu.xiaoyi.com",
        countryCode = "UA"
    ),
    USA(
        code = "USA",
        displayName = "North America",
        displayNameRes = R.string.region_usa,
        baseUrl = "https://gw-us.xiaoyi.com",
        countryCode = "US"
    ),
    ASIA(
        code = "SEA",
        displayName = "Asia / Singapore",
        displayNameRes = R.string.region_asia,
        baseUrl = "https://gw-sg.xiaoyi.com",
        countryCode = "SG"
    ),
    CHINA(
        code = "CHN",
        displayName = "China",
        displayNameRes = R.string.region_china,
        baseUrl = "https://api.xiaoyi.com",
        countryCode = "CN",
        isChina = true
    );

    companion object {
        fun fromCode(code: String?): YiRegion =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: EUROPE
    }
}
