package com.edureminder.quicktube.core.designsystem

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class EmojiPackState(
    val installed: Boolean = false,
    val enabled: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null,
    val fontPath: String? = null,
)

/**
 * Holds the app-wide iOS 26.4 Emoji Pack state.
 * Android implementation downloads iOS26.4_emojis_by_CT.ttf (from GitHub or official Vercel CDN)
 * and builds a composite Typeface (Jakarta text + iOS 26.4 Emoji fallback) applied across the whole app.
 */
object IosEmojiPack {
    const val GITHUB_URL = "https://raw.githubusercontent.com/nadimsheikhofficial67-png/N-Downloader-Mobile/main/iOS26.4_emojis_by_CT.ttf"
    const val CDN_URL = "https://n-downloader-admin.vercel.app/iOS26.4_emojis_by_CT.ttf"

    private val _state = MutableStateFlow(EmojiPackState())
    val state: StateFlow<EmojiPackState> = _state.asStateFlow()

    fun updateState(transform: (EmojiPackState) -> EmojiPackState) {
        _state.value = transform(_state.value)
    }

    fun activeFontFile(): File? {
        val s = _state.value
        if (!s.enabled || !s.installed) return null
        return s.fontPath?.let(::File)?.takeIf { it.exists() && it.length() > 1024L }
    }
}

/** Platform hook: builds a FontFamily that combines [base] with the downloaded iOS 26.4 Emoji TTF when enabled. */
@androidx.compose.runtime.Composable
internal expect fun rememberAppFontFamily(base: androidx.compose.ui.text.font.FontFamily): androidx.compose.ui.text.font.FontFamily
