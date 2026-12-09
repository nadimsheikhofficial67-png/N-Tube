package com.edureminder.quicktube.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.edureminder.quicktube.core.common.Branding
import com.edureminder.quicktube.core.designsystem.LocalQtExtras
import com.edureminder.quicktube.core.designsystem.icon.BrandIcons
import com.edureminder.quicktube.core.designsystem.icon.QtIcons
import com.edureminder.quicktube.core.designsystem.liquidGlass
import com.edureminder.quicktube.core.designsystem.pressable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.prefs.Preferences

private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }
private fun JsonObject.str(key: String, def: String = ""): String = this[key]?.jsonPrimitive?.contentOrNull ?: def
private fun JsonObject.int(key: String, def: Int = 0): Int = this[key]?.jsonPrimitive?.intOrNull ?: def
private fun JsonObject.bool(key: String, def: Boolean = false): Boolean = this[key]?.jsonPrimitive?.booleanOrNull ?: def

data class RemoteAdminConfig(
    val maintenance: Boolean = false,
    val maintenanceMsg: String = "N Downloader is currently under scheduled maintenance. Please check our Telegram channel for updates.",
    val forceUpdate: Boolean = false,
    val latestVersion: String = "1.0.8",
    val updateUrl: String = Branding.TELEGRAM_URL,
    val noticeActive: Boolean = false,
    val noticeId: Int = 0,
    val noticeTitle: String = "Official Notice",
    val noticeMsg: String = "Welcome to N Downloader! Join our Telegram channel for updates.",
    val noticeUrl: String = Branding.TELEGRAM_URL,
) {
    companion object {
        fun fromJson(raw: String?): RemoteAdminConfig? = runCatching {
            if (raw.isNullOrBlank() || !raw.trim().startsWith("{")) return null
            val o = jsonParser.parseToJsonElement(raw.trim()).jsonObject
            RemoteAdminConfig(
                maintenance = o.int("m", 0) == 1 || o.bool("maintenance", false),
                maintenanceMsg = o.str("mm", o.str("maintenanceMsg", "N Downloader is currently under maintenance.")).ifBlank { "N Downloader is currently under maintenance." },
                forceUpdate = o.int("u", 0) == 1 || o.bool("forceUpdate", false),
                latestVersion = o.str("uv", o.str("latestVersion", "1.0.9")).ifBlank { "1.0.9" },
                updateUrl = o.str("ul", o.str("updateUrl", Branding.TELEGRAM_URL)).ifBlank { Branding.TELEGRAM_URL },
                noticeActive = o.int("n", 0) == 1 || o.bool("noticeActive", false),
                noticeId = o.int("ni", o.int("noticeId", 1)),
                noticeTitle = o.str("nt", o.str("noticeTitle", "Official Notice")).ifBlank { "Official Notice" },
                noticeMsg = o.str("nm", o.str("noticeMsg", "Welcome to N Downloader! Join our Telegram channel for updates.")).ifBlank { "Welcome to N Downloader! Join our Telegram channel for updates." },
                noticeUrl = o.str("nl", o.str("noticeUrl", Branding.TELEGRAM_URL)).ifBlank { Branding.TELEGRAM_URL },
            )
        }.getOrNull()
    }
}

object NDownloaderState {
    private val prefs = Preferences.userRoot().node("com/edureminder/quicktube/ndownloader")

    private val _showTelegramPopup = MutableStateFlow(!prefs.getBoolean("tg_popup_dismissed_v2", false))
    val showTelegramPopup: StateFlow<Boolean> = _showTelegramPopup

    private val _adminConfig = MutableStateFlow(RemoteAdminConfig())
    val adminConfig: StateFlow<RemoteAdminConfig> = _adminConfig

    private val _dismissedNoticeId = MutableStateFlow(prefs.getInt("dismissed_notice_id", -1))
    val dismissedNoticeId: StateFlow<Int> = _dismissedNoticeId

    /** True whenever any modal overlay (Telegram popup, Notice, Force Update, Maintenance) is covering the screen. */
    val hasActiveModal: Boolean
        get() {
            val c = _adminConfig.value
            val noticeShowing = c.noticeActive && c.noticeMsg.isNotBlank() && _dismissedNoticeId.value != c.noticeId
            return _showTelegramPopup.value || noticeShowing || c.forceUpdate || c.maintenance
        }

    fun dismissTelegramPopup(permanent: Boolean) {
        if (permanent) prefs.putBoolean("tg_popup_dismissed_v2", true)
        _showTelegramPopup.value = false
    }

    fun dismissNotice(id: Int) {
        prefs.putInt("dismissed_notice_id", id)
        _dismissedNoticeId.value = id
    }

    internal fun updateAdminConfig(cfg: RemoteAdminConfig) {
        if (!cfg.noticeActive) {
            prefs.putInt("dismissed_notice_id", -1)
            _dismissedNoticeId.value = -1
        }
        _adminConfig.value = cfg
    }
}

object TelegramAdminService {
    private const val BOT_TOKEN = "9230129547:AAHwXlXWIbAkf6ow3B4h38JjXEc_ZOdAh_g"
    private const val API_BASE = "https://api.telegram.org/bot$BOT_TOKEN"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    @Volatile private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            while (isActive) {
                fetchRemoteConfig()?.let { NDownloaderState.updateAdminConfig(it) }
                delay(3_000)
            }
        }
    }

    private fun fetchRemoteConfig(): RemoteAdminConfig? = runCatching {
        val req = Request.Builder().url("$API_BASE/getMyDescription").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val desc = jsonParser.parseToJsonElement(r.body.string()).jsonObject["result"]?.jsonObject?.str("description").orEmpty()
            RemoteAdminConfig.fromJson(desc)
        }
    }.getOrNull()
}

@Composable
fun NDownloaderModals() {
    val uri = LocalUriHandler.current
    val showTg by NDownloaderState.showTelegramPopup.collectAsState()
    val admin by NDownloaderState.adminConfig.collectAsState()
    val dismissedNoticeId by NDownloaderState.dismissedNoticeId.collectAsState()

    if (showTg) {
        TelegramWelcomeDialog(
            onJoin = {
                runCatching { uri.openUri(Branding.TELEGRAM_URL) }
                NDownloaderState.dismissTelegramPopup(permanent = true)
            },
            onDontShowAgain = { NDownloaderState.dismissTelegramPopup(permanent = true) },
            onNotNow = { NDownloaderState.dismissTelegramPopup(permanent = false) },
        )
    }

    if (admin.noticeActive && admin.noticeMsg.isNotBlank() && dismissedNoticeId != admin.noticeId) {
        AdminNoticeDialog(
            config = admin,
            onOpenLink = {
                if (admin.noticeUrl.isNotBlank()) runCatching { uri.openUri(admin.noticeUrl) }
                NDownloaderState.dismissNotice(admin.noticeId)
            },
            onDismiss = { NDownloaderState.dismissNotice(admin.noticeId) },
        )
    }

    if (admin.forceUpdate) {
        AdminForceUpdateDialog(
            config = admin,
            onUpdate = { runCatching { uri.openUri(admin.updateUrl.ifBlank { Branding.TELEGRAM_URL }) } },
        )
    }

    if (admin.maintenance) {
        AdminMaintenanceOverlay(
            config = admin,
            onOpenTelegram = { runCatching { uri.openUri(Branding.TELEGRAM_URL) } },
        )
    }
}

@Composable
private fun TelegramWelcomeDialog(
    onJoin: () -> Unit,
    onDontShowAgain: () -> Unit,
    onNotNow: () -> Unit,
) {
    Dialog(onDismissRequest = onNotNow) {
        Column(
            Modifier
                .width(370.dp)
                .shadow(24.dp, RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF24262B))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(28.dp))
                .padding(horizontal = 24.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF28A8E9)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    BrandIcons.Telegram,
                    contentDescription = "Telegram",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "Join N Downloader Telegram",
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "Updates, polls, feature requests and community feedback now live in the N Downloader Telegram channel (t.me/nfliexbd788899).",
                color = Color(0xFFB5B8BE),
                fontSize = 14.5.sp,
                lineHeight = 21.sp,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFF2F3F5))
                        .pressable(scaleDown = 0.96f, onClick = onJoin)
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Join Telegram",
                        color = Color(0xFF14161A),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Don't show again",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onDontShowAgain)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Not now",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onNotNow)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun AdminNoticeDialog(
    config: RemoteAdminConfig,
    onOpenLink: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ex = LocalQtExtras.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(420.dp)
                .liquidGlass(radius = 28.dp, elevated = true)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(54.dp).clip(CircleShape).background(ex.brand),
                contentAlignment = Alignment.Center,
            ) {
                Icon(QtIcons.Notifications, null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text(config.noticeTitle.ifBlank { "Official Notice" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(config.noticeMsg, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("Close")
                }
                if (config.noticeUrl.isNotBlank()) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(50))
                            .background(ex.brand)
                            .pressable(scaleDown = 0.96f, onClick = onOpenLink),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Open Link", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminForceUpdateDialog(
    config: RemoteAdminConfig,
    onUpdate: () -> Unit,
) {
    val ex = LocalQtExtras.current
    Dialog(onDismissRequest = {}) {
        Column(
            Modifier
                .width(420.dp)
                .liquidGlass(radius = 28.dp, elevated = true)
                .padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(58.dp).clip(CircleShape).background(ex.brand),
                contentAlignment = Alignment.Center,
            ) {
                Icon(QtIcons.Download, null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text("Update Required (v${config.latestVersion})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(
                "A new required update (version ${config.latestVersion}) of N Downloader is available. Please update now to continue using all features.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(ex.brand)
                    .pressable(scaleDown = 0.96f, onClick = onUpdate),
                contentAlignment = Alignment.Center,
            ) {
                Text("Update Now", color = Color.White, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun AdminMaintenanceOverlay(
    config: RemoteAdminConfig,
    onOpenTelegram: () -> Unit,
) {
    val ex = LocalQtExtras.current
    Surface(Modifier.fillMaxSize(), color = Color(0xF20B0D13)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .widthIn(max = 460.dp)
                    .padding(24.dp)
                    .liquidGlass(radius = 30.dp, elevated = true)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(68.dp).clip(CircleShape).background(Color(0xFFFF8A3D).copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(QtIcons.Bolt, null, tint = Color(0xFFFF8A3D), modifier = Modifier.size(36.dp))
                }
                Spacer(Modifier.height(18.dp))
                Text("Under Maintenance", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(12.dp))
                Text(
                    config.maintenanceMsg,
                    color = Color(0xFFB5B8BE),
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp,
                )
                Spacer(Modifier.height(26.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(ex.brand)
                        .pressable(scaleDown = 0.96f, onClick = onOpenTelegram),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(BrandIcons.Telegram, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        Text("Check Updates on Telegram", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
                    }
                }
            }
        }
    }
}
