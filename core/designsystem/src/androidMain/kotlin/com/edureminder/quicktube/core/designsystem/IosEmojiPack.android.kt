package com.edureminder.quicktube.core.designsystem

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily as NativeFontFamily
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val EMOJI_PREFS = "n_downloader_ios_emoji"
private const val KEY_ENABLED = "enabled"

object IosEmojiInstaller {
    private var inited = false

    fun fontFile(context: Context): File = File(File(context.filesDir, "fonts").apply { mkdirs() }, "iOS26.4_emojis.ttf")

    fun init(context: Context) {
        if (inited) return
        inited = true
        val f = fontFile(context)
        val installed = f.exists() && f.length() > 1_000_000L
        val prefs = context.applicationContext.getSharedPreferences(EMOJI_PREFS, Context.MODE_PRIVATE)
        val enabled = installed && prefs.getBoolean(KEY_ENABLED, true)
        IosEmojiPack.updateState {
            it.copy(installed = installed, enabled = enabled, fontPath = if (installed) f.absolutePath else null)
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val f = fontFile(context)
        val installed = f.exists() && f.length() > 1_000_000L
        val finalEnabled = enabled && installed
        context.applicationContext.getSharedPreferences(EMOJI_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, finalEnabled).apply()
        IosEmojiPack.updateState {
            it.copy(installed = installed, enabled = finalEnabled, fontPath = if (installed) f.absolutePath else null, error = null)
        }
    }

    fun remove(context: Context) {
        runCatching { fontFile(context).delete() }
        context.applicationContext.getSharedPreferences(EMOJI_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, false).apply()
        IosEmojiPack.updateState { EmojiPackState() }
    }

    suspend fun downloadAndApply(context: Context): Boolean {
        val target = fontFile(context)
        val tmp = File(target.parentFile, "iOS26.4_emojis.ttf.part")
        IosEmojiPack.updateState { it.copy(downloading = true, progress = 0f, error = null) }
        val urls = listOf(IosEmojiPack.CDN_URL, IosEmojiPack.GITHUB_URL)
        val ok = withContext(Dispatchers.IO) {
            for (u in urls) {
                val downloaded = runCatching {
                    val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000
                        readTimeout = 20_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "N-Downloader/1.0.8")
                    }
                    try {
                        if (conn.responseCode !in 200..299) return@runCatching false
                        val total = conn.contentLengthLong.coerceAtLeast(30_000_000L)
                        var done = 0L
                        conn.inputStream.use { input ->
                            tmp.outputStream().buffered(65536).use { out ->
                                val buf = ByteArray(32768)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    out.write(buf, 0, n)
                                    done += n
                                    IosEmojiPack.updateState { st -> st.copy(progress = (done.toFloat() / total).coerceIn(0f, 0.99f)) }
                                }
                            }
                        }
                        if (tmp.length() > 1_000_000L) {
                            if (target.exists()) target.delete()
                            tmp.renameTo(target)
                            true
                        } else {
                            tmp.delete()
                            false
                        }
                    } finally {
                        conn.disconnect()
                    }
                }.getOrDefault(false)
                if (downloaded) return@withContext true
            }
            false
        }
        if (ok) {
            context.applicationContext.getSharedPreferences(EMOJI_PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, true).apply()
            IosEmojiPack.updateState {
                it.copy(installed = true, enabled = true, downloading = false, progress = 1f, error = null, fontPath = target.absolutePath)
            }
            return true
        } else {
            runCatching { tmp.delete() }
            IosEmojiPack.updateState { it.copy(downloading = false, error = "Download failed — check internet and retry") }
            return false
        }
    }
}

@Composable
internal actual fun rememberAppFontFamily(base: FontFamily): FontFamily {
    val context = LocalContext.current
    val state by IosEmojiPack.state.collectAsStateWithLifecycle()
    return remember(base, state.enabled, state.fontPath) {
        IosEmojiInstaller.init(context)
        val file = IosEmojiPack.activeFontFile() ?: return@remember base
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val emojiFamily = NativeFontFamily.Builder(Font.Builder(file).build()).build()
                val textFamily = NativeFontFamily.Builder(
                    Font.Builder(File("/system/fonts/Roboto-Regular.ttf")).build()
                ).build()
                val composite = Typeface.CustomFallbackBuilder(textFamily)
                    .addCustomFallback(emojiFamily)
                    .build()
                FontFamily(composite)
            }.getOrElse {
                runCatching { FontFamily(Typeface.createFromFile(file)) }.getOrDefault(base)
            }
        } else {
            runCatching { FontFamily(Typeface.createFromFile(file)) }.getOrDefault(base)
        }
    }
}
