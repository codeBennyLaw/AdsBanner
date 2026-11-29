package com.adsbanner.clean.update

import android.content.Context
import android.telephony.TelephonyManager
import org.json.JSONObject
import java.util.TimeZone

internal object UpdateNetwork {
    private const val COUNTRY_ENDPOINT = "https://api.country.is/"
    private val mainlandZones = setOf("Asia/Shanghai", "Asia/Chongqing", "Asia/Chungking", "Asia/Harbin",
        "Asia/Urumqi", "Asia/Kashgar", "PRC")
    private val countryCode = Regex("[A-Za-z]{2}")

    fun preferredSource(context: Context, http: ReleaseHttp): ReleaseSource {
        val ipCountry = runCatching {
            val response = http.text(COUNTRY_ENDPOINT, retry = false, timeoutMillis = 1_500)
            JSONObject(checkNotNull(response.body)).optString("country")
        }.getOrNull()
        val networkCountry = runCatching {
            context.getSystemService(TelephonyManager::class.java)?.networkCountryIso
        }.getOrNull()
        return sourceFor(ipCountry, networkCountry, TimeZone.getDefault().id)
    }

    fun sourceFor(ipCountry: String?, networkCountry: String?, timeZone: String): ReleaseSource {
        val country = sequenceOf(ipCountry, networkCountry).filterNotNull()
            .firstOrNull { countryCode.matches(it) && !it.equals("XX", true) }
        val mainland = country?.equals("CN", true) ?: (timeZone in mainlandZones)
        return if (mainland) ReleaseSource.GITEE else ReleaseSource.GITHUB
    }
}
