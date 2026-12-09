package com.edureminder.quicktube.core.common

/** What QuickTube writes into saved files: the end of every file name, and the files' description / tags. */
object Branding {
    const val APP = "N Tube"
    const val DOMAIN = "nstdio-bangladesh.netlify.app"
    const val URL = "https://nstdio-bangladesh.netlify.app/"

    const val GITHUB_URL = "https://github.com/nadimsheikhofficial67-png"
    const val TELEGRAM_URL = "https://t.me/nfliexbd788899"
    const val INSTAGRAM_URL = "https://www.instagram.com/ex.nadimm?utm_source=qr&gwpx=MWM5NXBrcHMydjc1eg=="
    const val WEBSITE_URL = "https://n-downloader-admin.vercel.app/"
    const val FACEBOOK_URL = "https://www.facebook.com/share/1cv3R8uB22/"

    /**
     * Added to the end of every file name, before the extension. Letters, digits, spaces, a dash and dots only, so the
     * name stays valid on every phone, SD card (FAT32/exFAT), computer and cloud drive.
     */
    const val FILE_SUFFIX = " - $APP"

    const val DESCRIPTION = "Downloaded with $APP"
    const val ENCODER = APP

    val KEYWORDS = listOf(
        APP,
        "N Downloader",
        "video downloader",
        "YouTube downloader",
        "YouTube to MP3",
        "YouTube to MP4",
        "Facebook video downloader",
        "Instagram reels downloader",
        "TikTok downloader without watermark",
        "4K video downloader",
        "HD video downloader",
        "music downloader",
        "MP3 converter",
        "offline video player",
        "free video downloader",
        "status saver",
    )

    /** "Song (720p)" → "Song (720p) - N Downloader"; a name that already ends with it is left alone. */
    fun fileName(base: String): String = if (base.endsWith(FILE_SUFFIX)) base else base + FILE_SUFFIX
}
