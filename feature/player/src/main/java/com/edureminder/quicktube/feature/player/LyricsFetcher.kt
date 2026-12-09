package com.edureminder.quicktube.feature.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

data class SyncedLyricLine(
    val timeMs: Long,
    val text: String,
)

data class LyricsResult(
    val lines: List<SyncedLyricLine>,
    val synced: Boolean,
    val provider: String,
)

/**
 * Fetches time-synced lyrics using N-Chord's LyricsPlus mirror race (Apple Music / QQ / Musixmatch)
 * with automatic fallback to LRCLIB so Bengali, Hindi, and English songs almost always have live lyrics.
 */
object LyricsFetcher {
    private val mirrors = listOf(
        "https://lyricsplus.prjktla.my.id",
        "https://lyricsplus.atomix.one",
        "https://lyricsplus.binimum.org",
        "https://lyricsplus.prjktla.workers.dev",
        "https://lyricsplus-seven.vercel.app",
    )
    private val lastGood = AtomicReference<String?>(null)
    private val cache = ConcurrentHashMap<String, LyricsResult>()

    suspend fun fetch(title: String, artist: String, durationMs: Long): LyricsResult? {
        val cleanTitle = cleanQuery(title)
        val cleanArtist = artist.removeSuffix(" - Topic").substringBefore(",").trim()
        val key = "$cleanTitle|$cleanArtist".lowercase()
        cache[key]?.let { return it }

        val fromPlus = fetchFromLyricsPlus(cleanTitle, cleanArtist, durationMs)
        if (fromPlus != null) {
            cache[key] = fromPlus
            return fromPlus
        }
        val fromLrcLib = fetchFromLrcLib(cleanTitle, cleanArtist, durationMs)
        if (fromLrcLib != null) {
            cache[key] = fromLrcLib
            return fromLrcLib
        }
        return null
    }

    private fun cleanQuery(raw: String): String = raw
        .replace(Regex("""\[[^\]]*\]|\([^)]*(official|video|audio|lyrics|lyric|hd|4k|mv|feat|ft\.)[^)]*\)""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*\|\s*.*$"""), "")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private suspend fun fetchFromLyricsPlus(title: String, artist: String, durationMs: Long): LyricsResult? = coroutineScope {
        val ordered = lastGood.get()?.let { listOf(it) + mirrors.filterNot { m -> m == it } } ?: mirrors
        val pending = ordered.map { host ->
            host to async(Dispatchers.IO) { queryMirror(host, title, artist, durationMs) }
        }.toMutableList()
        try {
            while (pending.isNotEmpty()) {
                val (host, res) = select {
                    pending.forEach { (h, job) -> job.onAwait { h to it } }
                }
                pending.removeAll { it.first == host }
                if (res != null && res.lines.isNotEmpty()) {
                    lastGood.set(host)
                    return@coroutineScope res
                }
            }
            null
        } finally {
            pending.forEach { it.second.cancel() }
        }
    }

    private fun queryMirror(host: String, title: String, artist: String, durationMs: Long): LyricsResult? {
        val sec = (durationMs / 1000L).coerceAtLeast(0L)
        val sb = StringBuilder("$host/v2/lyrics/get?title=${enc(title)}&artist=${enc(artist)}")
        if (sec > 0) sb.append("&duration=$sec")
        val body = httpGet(sb.toString()) ?: return null
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val arr = json.optJSONArray("lyrics") ?: return null
        val lines = mutableListOf<SyncedLyricLine>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val time = o.optLong("time", -1L)
            var text = o.optString("text", "").trim()
            if (text.isBlank()) {
                val syl = o.optJSONArray("syllabus")
                if (syl != null && syl.length() > 0) {
                    val b = StringBuilder()
                    for (j in 0 until syl.length()) {
                        b.append(syl.optJSONObject(j)?.optString("text", "").orEmpty())
                    }
                    text = b.toString().trim()
                }
            }
            if (text.isNotBlank() && time >= 0L) {
                lines.add(SyncedLyricLine(time, text))
            }
        }
        return if (lines.isNotEmpty()) LyricsResult(lines, synced = true, provider = "LyricsPlus") else null
    }

    private suspend fun fetchFromLrcLib(title: String, artist: String, durationMs: Long): LyricsResult? = withContext(Dispatchers.IO) {
        val url = "https://lrclib.net/api/search?track_name=${enc(title)}&artist_name=${enc(artist)}"
        val body = httpGet(url) ?: return@withContext null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return@withContext null
        if (arr.length() == 0) return@withContext null
        val targetSec = durationMs / 1000.0
        var bestSynced: JSONObject? = null
        var bestPlain: JSONObject? = null
        var bestDiff = Double.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val synced = o.optString("syncedLyrics", "")
            val plain = o.optString("plainLyrics", "")
            val dur = o.optDouble("duration", -1.0)
            val diff = if (targetSec > 0 && dur > 0) kotlin.math.abs(dur - targetSec) else 0.0
            if (synced.isNotBlank() && diff < bestDiff) {
                bestDiff = diff
                bestSynced = o
            }
            if (plain.isNotBlank() && bestPlain == null) bestPlain = o
        }
        bestSynced?.let { o ->
            val parsed = parseLrc(o.optString("syncedLyrics"))
            if (parsed.isNotEmpty()) return@withContext LyricsResult(parsed, synced = true, provider = "LRCLIB")
        }
        bestPlain?.let { o ->
            val lines = o.optString("plainLyrics").lines().map { it.trim() }.filter { it.isNotBlank() }
                .mapIndexed { idx, t -> SyncedLyricLine(idx * 4000L, t) }
            if (lines.isNotEmpty()) return@withContext LyricsResult(lines, synced = false, provider = "LRCLIB")
        }
        null
    }

    private val lrcRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]""")

    private fun parseLrc(lrc: String): List<SyncedLyricLine> {
        val out = mutableListOf<SyncedLyricLine>()
        lrc.lines().forEach { line ->
            val matches = lrcRegex.findAll(line).toList()
            if (matches.isEmpty()) return@forEach
            val text = line.replace(lrcRegex, "").trim()
            if (text.isBlank()) return@forEach
            matches.forEach { m ->
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = m.groupValues[3]
                val ms = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                out.add(SyncedLyricLine(min * 60_000L + sec * 1000L + ms, text))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun httpGet(url: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 6000
            setRequestProperty("User-Agent", "N-Downloader/1.0.8 (Android)")
        }
        try {
            if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
