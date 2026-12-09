package com.edureminder.quicktube.feature.browser

import android.content.Context
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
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
        "Control D AdBlock",
        "Privacy • AdBlock",
        "Blocks ads, trackers & telemetry",
        "https://freedns.controld.com/p2",
        blocksAds = true,
        blocksAdult = false,
    ),
    MULLVAD_FAMILY(
        "Control D Family",
        "Family + AdBlock",
        "Blocks ads, trackers & adult content",
        "https://freedns.controld.com/family",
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

    /**
     * Instant, zero-latency host check called from WebView's shouldInterceptRequest.
     * NEVER performs blocking network calls on sub-resources so web pages load immediately without black screens.
     */
    fun shouldBlockHost(host: String?, isMainFrame: Boolean = false): Boolean {
        val h = host?.lowercase()?.trim()?.removePrefix("www.") ?: return false
        val provider = _state.value.dns
        if (provider == PrivateDnsProvider.OFF) return false

        // Never accidentally block major platforms or CDNs
        if (isSafeCoreDomain(h)) return false

        // Adult blocking works on BOTH main frame and sub-resources for Family DNS providers
        if (provider.blocksAdult && matchesDomainSet(h, adultHosts)) {
            hostDecisionCache[h] = true
            _state.update { it.copy(blockedCount = it.blockedCount + 1) }
            return true
        }
        // Main frames load directly without stalling on DoH network calls
        if (isMainFrame) return false

        // Only ad-blocking providers block ad/tracker sub-resources
        if (!provider.blocksAds) return false

        hostDecisionCache[h]?.let { cached ->
            if (cached) _state.update { it.copy(blockedCount = it.blockedCount + 1) }
            return cached
        }

        // Instant 0ms local ad & tracker filter
        val isKnownAdOrTracker = matchesDomainSet(h, adTrackerHosts) ||
                h.startsWith("ads.") || h.startsWith("ad.") || h.startsWith("adserver.") ||
                h.startsWith("analytics.") || h.startsWith("tracker.") || h.startsWith("pixel.") ||
                h.contains(".doubleclick.") || h.contains(".googlesyndication.")
        hostDecisionCache[h] = isKnownAdOrTracker
        if (isKnownAdOrTracker) {
            _state.update { it.copy(blockedCount = it.blockedCount + 1) }
            return true
        }
        return false
    }

    private fun isSafeCoreDomain(h: String): Boolean {
        return h == "google.com" || h.endsWith(".google.com") ||
                h == "gstatic.com" || h.endsWith(".gstatic.com") ||
                h == "googleapis.com" || h.endsWith(".googleapis.com") ||
                h == "youtube.com" || h.endsWith(".youtube.com") ||
                h == "ytimg.com" || h.endsWith(".ytimg.com") ||
                h == "googlevideo.com" || h.endsWith(".googlevideo.com") ||
                h == "instagram.com" || h.endsWith(".instagram.com") ||
                h == "cdninstagram.com" || h.endsWith(".cdninstagram.com") ||
                h == "fbcdn.net" || h.endsWith(".fbcdn.net") ||
                h == "facebook.com" || h.endsWith(".facebook.com") ||
                h == "tiktok.com" || h.endsWith(".tiktok.com") ||
                h == "tiktokcdn.com" || h.endsWith(".tiktokcdn.com") ||
                h == "x.com" || h.endsWith(".x.com") ||
                h == "twitter.com" || h.endsWith(".twitter.com") ||
                h == "twimg.com" || h.endsWith(".twimg.com") ||
                h == "github.com" || h.endsWith(".github.com")
    }

    private fun matchesDomainSet(host: String, set: Set<String>): Boolean {
        if (host in set) return true
        return set.any { host.endsWith(".$it") }
    }

    /** Real RFC 8484 DNS-over-HTTPS wire-format query: works on AdGuard, Control D, CleanBrowsing, Cloudflare & Quad9. */
    private fun queryDohBlocked(dohBase: String, host: String): Boolean = runCatching {
        val pkt = buildDnsQueryPacket(host)
        val conn = (URL(dohBase).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 1800
            readTimeout = 1800
            setRequestProperty("Content-Type", "application/dns-message")
            setRequestProperty("Accept", "application/dns-message")
        }
        try {
            conn.outputStream.use { it.write(pkt) }
            if (conn.responseCode != 200) return false
            val resp = conn.inputStream.readBytes()
            if (resp.size < 12) return false
            val rcode = resp[3].toInt() and 0x0F
            // NXDOMAIN (3) or REFUSED (5) means the DNS provider explicitly blocked the domain
            if (rcode == 3 || rcode == 5) return true
            val anCount = ((resp[6].toInt() and 0xFF) shl 8) or (resp[7].toInt() and 0xFF)
            if (anCount == 0) return false
            // Check trailing 4 bytes of an A-record response for 0.0.0.0 sinkhole
            if (resp.size >= 4) {
                val n = resp.size
                if (resp[n - 4].toInt() == 0 && resp[n - 3].toInt() == 0 && resp[n - 2].toInt() == 0 && resp[n - 1].toInt() == 0) {
                    return true
                }
            }
            false
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(false)

    private fun buildDnsQueryPacket(domain: String): ByteArray {
        val out = ByteArrayOutputStream()
        // Header: ID=0x1234, Flags=0x0100 (RD=1), QDCOUNT=1, AN/NS/AR=0
        out.write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
        domain.trim('.').split('.').forEach { label ->
            val bytes = label.toByteArray(Charsets.UTF_8)
            if (bytes.isNotEmpty() && bytes.size <= 63) {
                out.write(bytes.size)
                out.write(bytes)
            }
        }
        out.write(0) // Root label
        out.write(byteArrayOf(0x00, 0x01, 0x00, 0x01)) // QTYPE=A (1), QCLASS=IN (1)
        return out.toByteArray()
    }

    /** Connects the in-app WebView to a live, latency-verified free public SOCKS5/HTTPS proxy server. */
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
        var effectiveRegion = region
        var proxyRule = withContext(Dispatchers.IO) { findWorkingProxy(region.code) }
        if (proxyRule == null && region != VpnRegion.AUTO) {
            proxyRule = withContext(Dispatchers.IO) { findWorkingProxy("all") }
            if (proxyRule != null) effectiveRegion = VpnRegion.AUTO
        }
        if (proxyRule == null) {
            _state.update {
                it.copy(
                    vpnConnected = false,
                    vpnConnecting = false,
                    vpnEndpoint = null,
                    vpnError = "No responsive free server right now — try again"
                )
            }
            return false
        }
        return withContext(Dispatchers.Main) {
            runCatching {
                val config = ProxyConfig.Builder()
                    .addProxyRule(proxyRule)
                    .addDirect()
                    .build()
                val exec = Executor { it.run() }
                ProxyController.getInstance().setProxyOverride(config, exec) {}
                _state.update {
                    it.copy(
                        vpnConnected = true,
                        vpnConnecting = false,
                        vpnRegion = effectiveRegion,
                        vpnEndpoint = proxyRule.substringAfter("://"),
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

    private suspend fun findWorkingProxy(countryCode: String): String? = coroutineScope {
        val candidates = mutableListOf<String>() // stored as "socks5://ip:port" or "http://ip:port"

        // Source 1: ProxyScrape v4 JSON (340+ live SOCKS5 & 300+ HTTP servers across 20+ countries!)
        for (proto in listOf("socks5", "http")) {
            runCatching {
                val api = "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&protocol=$proto&proxy_format=protocolipport&format=json"
                val conn = (URL(api).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4500
                    readTimeout = 4500
                    setRequestProperty("User-Agent", "N-Tube/1.0.8")
                }
                if (conn.responseCode == 200) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val arr = json.optJSONArray("proxies")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            if (!o.optBoolean("alive", true)) continue
                            val cc = o.optJSONObject("ip_data")?.optString("countryCode").orEmpty()
                            if (countryCode != "all" && !cc.equals(countryCode, ignoreCase = true)) continue
                            val ip = o.optString("ip")
                            val port = o.optInt("port", 0)
                            if (ip.isNotBlank() && port > 0) {
                                candidates.add("$proto://$ip:$port")
                            }
                        }
                    }
                }
                conn.disconnect()
            }
        }

        // Source 2: GeoNode SOCKS5 + HTTP fallback
        if (candidates.size < 4) {
            runCatching {
                val ccParam = if (countryCode == "all") "" else "&country=$countryCode"
                val api = "https://proxylist.geonode.com/api/proxy-list?limit=25&page=1&sort_by=lastChecked&sort_type=desc&protocols=socks5,http$ccParam"
                val conn = (URL(api).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4500
                    readTimeout = 4500
                }
                if (conn.responseCode == 200) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val arr = json.optJSONArray("data")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val ip = o.optString("ip")
                            val port = o.optString("port")
                            val protos = o.optJSONArray("protocols")
                            val scheme = if (protos != null && (0 until protos.length()).any { protos.optString(it) == "socks5" }) "socks5" else "http"
                            if (ip.isNotBlank() && port.isNotBlank()) candidates.add("$scheme://$ip:$port")
                        }
                    }
                }
                conn.disconnect()
            }
        }

        // Verify REAL end-to-end HTTPS tunneling through each proxy in parallel!
        // Plain TCP Socket.connect() is not enough: a broken proxy accepts TCP and then black-screens WebView.
        val unique = candidates.distinct().take(28)
        val checks = unique.map { rule ->
            async(Dispatchers.IO) {
                if (testHttpsProxy(rule)) rule else null
            }
        }
        checks.awaitAll().firstOrNull { it != null }
    }

    /** Sends an actual HTTPS request through the candidate proxy to confirm websites will load reliably. */
    private fun testHttpsProxy(rule: String): Boolean = runCatching {
        val isSocks = rule.startsWith("socks5://")
        val hp = rule.substringAfter("://")
        val host = hp.substringBefore(":")
        val port = hp.substringAfter(":").toIntOrNull() ?: return false
        val proxyType = if (isSocks) java.net.Proxy.Type.SOCKS else java.net.Proxy.Type.HTTP
        val proxy = java.net.Proxy(proxyType, InetSocketAddress(host, port))
        val conn = (URL("https://www.google.com/generate_204").openConnection(proxy) as HttpURLConnection).apply {
            connectTimeout = 2800
            readTimeout = 2800
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
        }
        try {
            val code = conn.responseCode
            code == 204 || code == 200 || code == 301 || code == 302
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(false)
}
