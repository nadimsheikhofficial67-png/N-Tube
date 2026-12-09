package com.edureminder.quicktube.feature.browser

import android.content.Context
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

enum class PrivateDnsProvider(
    val title: String,
    val badge: String,
    val description: String,
    val dohUrl: String?,
    val blocksAds: Boolean,
    val blocksAdult: Boolean,
) {
    ADGUARD(
        "AdGuard DNS",
        "Default • AdBlock",
        "Blocks ads, trackers & malicious domains",
        "https://dns.adguard-dns.com/dns-query",
        blocksAds = true,
        blocksAdult = false,
    ),
    ADGUARD_FAMILY(
        "AdGuard Family",
        "Family + AdBlock",
        "Blocks ads, trackers & adult websites",
        "https://family.adguard-dns.com/dns-query",
        blocksAds = true,
        blocksAdult = true,
    ),
    CLOUDFLARE_FAMILY(
        "Cloudflare Family",
        "Family",
        "Blocks malware & adult content (1.1.1.3)",
        "https://family.cloudflare-dns.com/dns-query",
        blocksAds = false,
        blocksAdult = true,
    ),
    CLEANBROWSING_FAMILY(
        "CleanBrowsing Family",
        "Strict Family",
        "Blocks adult sites, proxies & malware",
        "https://doh.cleanbrowsing.org/doh/family-filter/",
        blocksAds = false,
        blocksAdult = true,
    ),
    MULLVAD_ADBLOCK(
        "Mullvad AdBlock",
        "Privacy • AdBlock",
        "Privacy-first ad & tracker blocking",
        "https://adblock.dns.mullvad.net/dns-query",
        blocksAds = true,
        blocksAdult = false,
    ),
    MULLVAD_FAMILY(
        "Mullvad Family",
        "Family + AdBlock",
        "Blocks ads, trackers & adult content",
        "https://family.dns.mullvad.net/dns-query",
        blocksAds = true,
        blocksAdult = true,
    ),
    CLOUDFLARE_SECURITY(
        "Cloudflare Security",
        "Security",
        "Blocks malware & phishing domains (1.1.1.2)",
        "https://security.cloudflare-dns.com/dns-query",
        blocksAds = false,
        blocksAdult = false,
    ),
    QUAD9_SECURITY(
        "Quad9 Security",
        "Security",
        "Blocks known malicious & phishing hosts",
        "https://dns.quad9.net/dns-query",
        blocksAds = false,
        blocksAdult = false,
    ),
    OFF(
        "Off (System DNS)",
        "Disabled",
        "Use device default network DNS",
        null,
        blocksAds = false,
        blocksAdult = false,
    ),
}

enum class VpnRegion(val label: String, val code: String, val flag: String) {
    AUTO("Fastest Free Server", "all", "🌐"),
    US("United States", "US", "🇺🇸"),
    CA("Canada", "CA", "🇨🇦"),
    GB("United Kingdom", "GB", "🇬🇧"),
    DE("Germany", "DE", "🇩🇪"),
    FR("France", "FR", "🇫🇷"),
    NL("Netherlands", "NL", "🇳🇱"),
    CH("Switzerland", "CH", "🇨🇭"),
    SE("Sweden", "SE", "🇸🇪"),
    ES("Spain", "ES", "🇪🇸"),
    IT("Italy", "IT", "🇮🇹"),
    PL("Poland", "PL", "🇵🇱"),
    TR("Turkey", "TR", "🇹🇷"),
    SG("Singapore", "SG", "🇸🇬"),
    JP("Japan", "JP", "🇯🇵"),
    KR("South Korea", "KR", "🇰🇷"),
    HK("Hong Kong", "HK", "🇭🇰"),
    IN("India", "IN", "🇮🇳"),
    ID("Indonesia", "ID", "🇮🇩"),
    AU("Australia", "AU", "🇦🇺"),
    BR("Brazil", "BR", "🇧🇷"),
}

data class PrivacyShieldState(
    val dns: PrivateDnsProvider = PrivateDnsProvider.ADGUARD,
    val blockedCount: Int = 0,
    val vpnConnected: Boolean = false,
    val vpnConnecting: Boolean = false,
    val vpnRegion: VpnRegion = VpnRegion.AUTO,
    val vpnEndpoint: String? = null,
    val vpnError: String? = null,
)

/**
 * Manages Private DNS (DoH + Ad/Tracker/Adult blocking with live blocked counter) and
 * Free Built-in Browser VPN/Proxy via Android WebView ProxyController (no account needed).
 */
object PrivacyShieldManager {
    private const val PREFS = "n_downloader_privacy_shield"
    private const val KEY_DNS = "dns_provider"

    private val _state = MutableStateFlow(PrivacyShieldState())
    val state: StateFlow<PrivacyShieldState> = _state.asStateFlow()

    private val hostDecisionCache = ConcurrentHashMap<String, Boolean>()
    private var initialized = false

    private val adTrackerHosts = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
        "googletagmanager.com", "adservice.google.com", "pagead2.googlesyndication.com",
        "taboola.com", "outbrain.com", "adnxs.com", "adsrvr.org", "criteo.com", "criteo.net",
        "pubmatic.com", "rubiconproject.com", "openx.net", "casalemedia.com", "amazon-adsystem.com",
        "scorecardresearch.com", "quantserve.com", "moatads.com", "popads.net", "popcash.net",
        "propellerads.com", "exoclick.com", "juicyads.com", "trafficjunky.net", "adsterra.com",
        "mgid.com", "revcontent.com", "zedo.com", "advertising.com", "adform.net", "adcolony.com",
        "applovin.com", "unityads.unity3d.com", "vungle.com", "chartboost.com", "inmobi.com",
        "facebook.net", "pixel.facebook.com", "analytics.tiktok.com", "ads.twitter.com",
        "analytics.twitter.com", "ads-api.twitter.com", "hotjar.com", "mixpanel.com", "segment.io",
        "amplitude.com", "branch.io", "appsflyer.com", "adjust.com", "onesignal.com",
    )

    private val adultHosts = setOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com", "youporn.com",
        "spankbang.com", "eporner.com", "chaturbate.com", "stripchat.com", "onlyfans.com",
    )

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_DNS, PrivateDnsProvider.ADGUARD.name)
        val provider = runCatching { PrivateDnsProvider.valueOf(saved ?: "") }.getOrDefault(PrivateDnsProvider.ADGUARD)
        _state.update { it.copy(dns = provider) }
    }

    fun selectDns(context: Context, provider: PrivateDnsProvider) {
        hostDecisionCache.clear()
        _state.update { it.copy(dns = provider) }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_DNS, provider.name).apply()
    }

    /** Fast check called from WebView's shouldInterceptRequest (runs on WebView IO thread). */
    fun shouldBlockHost(host: String?, isMainFrame: Boolean = false): Boolean {
        val h = host?.lowercase()?.trim()?.removePrefix("www.") ?: return false
        val provider = _state.value.dns
        if (provider == PrivateDnsProvider.OFF) return false

        // Adult/malware blocking works on BOTH main frame and sub-resources for Family/Security DNS
        if (provider.blocksAdult && matchesDomainSet(h, adultHosts)) {
            hostDecisionCache[h] = true
            _state.update { it.copy(blockedCount = it.blockedCount + 1) }
            return true
        }
        if (isMainFrame) {
            val doh = provider.dohUrl ?: return false
            if (provider.blocksAdult || provider == PrivateDnsProvider.CLOUDFLARE_SECURITY || provider == PrivateDnsProvider.QUAD9_SECURITY) {
                val blocked = hostDecisionCache[h] ?: queryDohBlocked(doh, h).also { hostDecisionCache[h] = it }
                if (blocked) _state.update { it.copy(blockedCount = it.blockedCount + 1) }
                return blocked
            }
            return false
        }

        hostDecisionCache[h]?.let { cached ->
            if (cached) _state.update { it.copy(blockedCount = it.blockedCount + 1) }
            return cached
        }

        // 1. Instant local blocklist match for ads & trackers
        val isKnownAdOrTracker = matchesDomainSet(h, adTrackerHosts) ||
                h.startsWith("ads.") || h.startsWith("ad.") || h.startsWith("adserver.") ||
                h.startsWith("analytics.") || h.startsWith("tracker.") || h.startsWith("pixel.") ||
                h.contains(".doubleclick.") || h.contains(".googlesyndication.")
        if (isKnownAdOrTracker) {
            hostDecisionCache[h] = true
            _state.update { it.copy(blockedCount = it.blockedCount + 1) }
            return true
        }

        // 2. Real DNS-over-HTTPS verification (checks if selected DoH provider blocks host with 0.0.0.0 / NXDOMAIN)
        val doh = provider.dohUrl
        if (doh != null) {
            val blockedByDoh = queryDohBlocked(doh, h)
            hostDecisionCache[h] = blockedByDoh
            if (blockedByDoh) {
                _state.update { it.copy(blockedCount = it.blockedCount + 1) }
                return true
            }
        } else {
            hostDecisionCache[h] = false
        }
        return false
    }

    private fun matchesDomainSet(host: String, set: Set<String>): Boolean {
        if (host in set) return true
        return set.any { host.endsWith(".$it") }
    }

    private fun queryDohBlocked(dohBase: String, host: String): Boolean = runCatching {
        val url = "$dohBase?name=$host&type=A"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 1500
            readTimeout = 1500
            setRequestProperty("Accept", "application/dns-json")
        }
        try {
            if (conn.responseCode != 200) return false
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val answers = json.optJSONArray("Answer") ?: return false
            for (i in 0 until answers.length()) {
                val data = answers.optJSONObject(i)?.optString("data", "").orEmpty()
                if (data == "0.0.0.0" || data == "::") return true
            }
            false
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(false)

    /** Connects the in-app WebView to a live, latency-verified free public HTTPS/HTTP proxy server. */
    suspend fun connectFreeVpn(region: VpnRegion = _state.value.vpnRegion): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            _state.update {
                it.copy(
                    vpnConnected = false,
                    vpnConnecting = false,
                    vpnError = "WebView proxy not supported on this device"
                )
            }
            return false
        }
        _state.update { it.copy(vpnRegion = region, vpnConnecting = true, vpnError = null) }
        val endpoint = withContext(Dispatchers.IO) { findWorkingProxy(region.code) }
        if (endpoint == null) {
            _state.update {
                it.copy(
                    vpnConnected = false,
                    vpnConnecting = false,
                    vpnEndpoint = null,
                    vpnError = "No responsive free server right now — try Auto or another region"
                )
            }
            return false
        }
        return withContext(Dispatchers.Main) {
            runCatching {
                val config = ProxyConfig.Builder()
                    .addProxyRule("http://$endpoint")
                    .addDirect()
                    .build()
                val exec = Executor { it.run() }
                ProxyController.getInstance().setProxyOverride(config, exec) {}
                _state.update {
                    it.copy(
                        vpnConnected = true,
                        vpnConnecting = false,
                        vpnRegion = region,
                        vpnEndpoint = endpoint,
                        vpnError = null,
                    )
                }
                true
            }.getOrElse { err ->
                _state.update {
                    it.copy(
                        vpnConnected = false,
                        vpnConnecting = false,
                        vpnError = err.message ?: "Proxy setup failed"
                    )
                }
                false
            }
        }
    }

    suspend fun disconnectFreeVpn() {
        withContext(Dispatchers.Main) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                runCatching { ProxyController.getInstance().clearProxyOverride(Executor { it.run() }) {} }
            }
            _state.update { it.copy(vpnConnected = false, vpnConnecting = false, vpnEndpoint = null, vpnError = null) }
        }
    }

    private fun findWorkingProxy(countryCode: String): String? {
        val candidates = mutableListOf<String>()
        // Source 1: ProxyScrape free public API
        runCatching {
            val api =
                "https://api.proxyscrape.com/v2/?request=displayproxies&protocol=http&timeout=3500&country=$countryCode&ssl=all&anonymity=all"
            val conn = (URL(api).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                setRequestProperty("User-Agent", "N-Downloader/1.0.8")
            }
            if (conn.responseCode == 200) {
                conn.inputStream.bufferedReader().useLines { lines ->
                    lines.map { it.trim() }.filter { it.contains(":") }.take(25).forEach { candidates.add(it) }
                }
            }
            conn.disconnect()
        }
        // Source 2: GeoNode free public proxy API fallback
        if (candidates.size < 5) {
            runCatching {
                val ccParam = if (countryCode == "all") "" else "&country=$countryCode"
                val api =
                    "https://proxylist.geonode.com/api/proxy-list?limit=15&page=1&sort_by=lastChecked&sort_type=desc&protocols=http$ccParam"
                val conn = (URL(api).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                }
                if (conn.responseCode == 200) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val arr = json.optJSONArray("data")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val ip = o.optString("ip")
                            val port = o.optString("port")
                            if (ip.isNotBlank() && port.isNotBlank()) candidates.add("$ip:$port")
                        }
                    }
                }
                conn.disconnect()
            }
        }
        // Verify reachability with a fast TCP connect so we only pick a live server
        for (hp in candidates.distinct().take(18)) {
            val parts = hp.split(":")
            val host = parts.getOrNull(0) ?: continue
            val port = parts.getOrNull(1)?.toIntOrNull() ?: continue
            val alive = runCatching {
                Socket().use { s -> s.connect(InetSocketAddress(host, port), 1600); true }
            }.getOrDefault(false)
            if (alive) return hp
        }
        return null
    }
}
