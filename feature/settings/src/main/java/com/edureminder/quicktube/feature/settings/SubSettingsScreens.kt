package com.edureminder.quicktube.feature.settings

import com.edureminder.quicktube.core.ui.readableWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.edureminder.quicktube.core.designsystem.BrandTitle
import com.edureminder.quicktube.core.designsystem.LocalQtExtras
import com.edureminder.quicktube.core.designsystem.QtCard
import com.edureminder.quicktube.core.designsystem.QtTopBar
import com.edureminder.quicktube.core.designsystem.icon.QtIcons
import android.os.Environment
import org.koin.compose.viewmodel.koinViewModel
import java.io.File
import java.util.Locale

private fun speedLabel(kbps: Int) = when {
    kbps <= 0 -> "Unlimited"
    kbps >= 1024 -> "${kbps / 1024} MB/s"
    else -> "$kbps KB/s"
}

private val speedSteps = listOf(0, 128, 256, 512, 1024, 2048, 5120)

@Composable
fun DownloadSettingsScreen(onBack: () -> Unit) {
    val vm = koinViewModel<SettingsViewModel>()
    val s by vm.settings.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<String?>(null) }
    Scaffold(topBar = { QtTopBar("Download settings", onBack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).readableWidth()) {
            GroupLabel("Storage")
            QtCard {
                val context = androidx.compose.ui.platform.LocalContext.current
                NavRow(QtIcons.Folder, "Download path", remember(s.downloadDir) { folderLabel(context, s.downloadDir) }) { dialog = "path" }
            }
            GroupLabel("Downloads")
            QtCard {
                NavRow(QtIcons.Hd, "Default quality", qualityLabel(s.defaultQuality)) { dialog = "quality" }
                RowDivider()
                SwitchRow("Save subtitles", "YouTube videos come with their captions (.srt) when they have them", s.saveSubtitles, QtIcons.Subtitles) { v ->
                    vm.update { it.copy(saveSubtitles = v) }
                }
            }
            GroupLabel("Network")
            QtCard {
                NavRow(QtIcons.Downloading, "Max download tasks", "Wi-Fi: ${s.maxTasksWifi} tasks · Mobile data: ${s.maxTasksMobile} tasks") { dialog = "tasks" }
                RowDivider()
                NavRow(QtIcons.Speed, "Download speed limit", speedLabel(s.speedLimitKbps)) { dialog = "speed" }
                RowDivider()
                SwitchRow("Download via mobile data", "Media will be downloaded using cellular data", s.allowMobileData, QtIcons.SignalCellular) { v ->
                    vm.update { it.copy(allowMobileData = v) }
                }
            }
        }
    }
    when (dialog) {
        "path" -> FolderPickerDialog(s.downloadDir, onPick = { p -> vm.update { it.copy(downloadDir = p) }; dialog = null }, onDismiss = { dialog = null })
        "quality" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Default quality") },
            text = {
                Column {
                    Text("The format the download sheet starts on. You can still pick another one.", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 8.dp))
                    qualityChoices.forEach { q -> RadioRow(qualityLabel(q), s.defaultQuality == q) { vm.update { it.copy(defaultQuality = q) }; dialog = null } }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Close") } },
        )
        "tasks" -> {
            var wifi by remember { mutableFloatStateOf(s.maxTasksWifi.toFloat()) }
            var mobile by remember { mutableFloatStateOf(s.maxTasksMobile.toFloat()) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("Max download tasks") },
                text = {
                    Column {
                        Text("Wi-Fi: ${wifi.toInt()} tasks")
                        Slider(wifi, { wifi = it }, valueRange = 1f..8f, steps = 6)
                        Text("Mobile data: ${mobile.toInt()} tasks")
                        Slider(mobile, { mobile = it }, valueRange = 1f..8f, steps = 6)
                        Text("Notice: Turning up this number might slow down your phone.", style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = { TextButton(onClick = { vm.update { it.copy(maxTasksWifi = wifi.toInt(), maxTasksMobile = mobile.toInt()) }; dialog = null }) { Text("OK") } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
            )
        }
        "speed" -> {
            var idx by remember { mutableFloatStateOf(speedSteps.indexOf(s.speedLimitKbps).coerceAtLeast(0).toFloat()) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("Download speed limit") },
                text = {
                    Column {
                        Text("If your phone gets slow while downloading, please reduce the limit.", style = MaterialTheme.typography.bodySmall)
                        Text(speedLabel(speedSteps[idx.toInt()]), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                        Slider(idx, { idx = it }, valueRange = 0f..(speedSteps.size - 1).toFloat(), steps = speedSteps.size - 2)
                    }
                },
                confirmButton = { TextButton(onClick = { vm.update { it.copy(speedLimitKbps = speedSteps[idx.toInt()]) }; dialog = null }) { Text("OK") } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
            )
        }
    }
}

private val qualityChoices = listOf("ASK", "P360", "P1080", "BEST", "AUDIO", "MP3")

private fun qualityLabel(q: String) = when (q) {
    "P360" -> "Fast (360p)"
    "P1080" -> "Full HD (1080p)"
    "BEST" -> "Best available (up to 4K)"
    "AUDIO" -> "Music (M4A)"
    "MP3" -> "Music (MP3)"
    else -> "High quality (720p)"
}

@Composable
fun NotificationSettingsScreen(onBack: () -> Unit) {
    val vm = koinViewModel<SettingsViewModel>()
    val s by vm.settings.collectAsStateWithLifecycle()
    Scaffold(topBar = { QtTopBar("Notifications", onBack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).readableWidth()) {
            NotificationPermissionBanner()
            GroupLabel("Download notifications")
            QtCard {
                SwitchRow("Download progress", "Show each download's progress (off: one quiet line while downloading)", s.notifyProgress, QtIcons.Downloading) { v -> vm.update { it.copy(notifyProgress = v) } }
                RowDivider()
                SwitchRow("Download completed", "Notify me when download is complete", s.notifyCompleted, QtIcons.CheckCircle) { v -> vm.update { it.copy(notifyCompleted = v) } }
            }
            GroupLabel("Subscriptions")
            QtCard {
                SwitchRow("New videos", "Notify me when channels I follow upload (checked a few times a day)", s.notifyRecommended, QtIcons.Notifications) { v -> vm.update { it.copy(notifyRecommended = v) } }
            }
        }
    }
}

@Composable
fun ThemeSettingsScreen(onBack: () -> Unit) = AppearanceScreen(onBack)

@Composable
fun RegionScreen(onBack: () -> Unit) {
    val vm = koinViewModel<SettingsViewModel>()
    val s by vm.settings.collectAsStateWithLifecycle()
    val countries = remember {
        listOf("") + Locale.getISOCountries().sortedBy { Locale("", it).displayCountry }
    }
    Scaffold(topBar = { QtTopBar("Content region", onBack) }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).readableWidth()) {
            item {
                Text("Trending and music feeds follow this region. Pull to refresh the feed after changing it.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
            items(countries) { c ->
                RadioRow(if (c.isEmpty()) "Auto (SIM / network)" else Locale("", c).displayCountry, s.contentRegion == c) {
                    vm.update { it.copy(contentRegion = c) }
                }
            }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    var devName by remember { mutableStateOf("Nadim Mahmud") }
    var devBio by remember { mutableStateOf("Creator & Developer of N Tube · N Studio Bangladesh") }
    var devAvatar by remember { mutableStateOf("https://github.com/nadimsheikhofficial67-png.png") }
    var devFollowers by remember { mutableStateOf<Int?>(null) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val conn = (java.net.URL("https://api.github.com/users/nadimsheikhofficial67-png").openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("User-Agent", "N-Downloader/1.0.8")
                }
                if (conn.responseCode == 200) {
                    val j = org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    j.optString("name").takeIf { it.isNotBlank() }?.let { devName = it }
                    j.optString("bio").takeIf { it.isNotBlank() }?.let { devBio = it }
                    j.optString("avatar_url").takeIf { it.isNotBlank() }?.let { devAvatar = it }
                    if (j.has("followers")) devFollowers = j.optInt("followers")
                }
                conn.disconnect()
            }
        }
    }

    Scaffold(topBar = { QtTopBar("About", onBack) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).readableWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier.padding(top = 8.dp, bottom = 14.dp).size(84.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                    .background(androidx.compose.ui.graphics.Color.White),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.Image(
                    com.edureminder.quicktube.core.designsystem.appLogoPainter(),
                    "N Downloader",
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Text("N Tube", style = BrandTitle.copy(color = MaterialTheme.colorScheme.onBackground))
            Text("Version ${appVersion(context)}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            Text(
                "Fast, private video, story, photo & music downloader with built-in browser, Private DNS, Free VPN, and Live Synced Lyrics.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 18.dp),
            )

            // Developer Profile Card (live from GitHub: nadimsheikhofficial67-png)
            QtCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    coil3.compose.AsyncImage(
                        model = devAvatar,
                        contentDescription = devName,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier
                            .size(86.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    )
                    Text(
                        devName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Text(
                        "@nadimsheikhofficial67-png",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(
                        devBio,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp, bottom = 14.dp),
                    )
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    ) {
                        TextButton(onClick = { runCatching { uriHandler.openUri(com.edureminder.quicktube.core.common.Branding.GITHUB_URL) } }) { Text("GitHub") }
                        TextButton(onClick = { runCatching { uriHandler.openUri(com.edureminder.quicktube.core.common.Branding.INSTAGRAM_URL) } }) { Text("Instagram") }
                        TextButton(onClick = { runCatching { uriHandler.openUri(com.edureminder.quicktube.core.common.Branding.FACEBOOK_URL) } }) { Text("Facebook") }
                        TextButton(onClick = { runCatching { uriHandler.openUri(com.edureminder.quicktube.core.common.Branding.TELEGRAM_URL) } }) { Text("Telegram") }
                        TextButton(onClick = { runCatching { uriHandler.openUri(com.edureminder.quicktube.core.common.Branding.WEBSITE_URL) } }) { Text("N Studio") }
                    }
                }
            }

            Text(
                "© 2026 N Tube · Proprietary Software by Nadim Mahmud (N Studio Bangladesh). All rights reserved.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 22.dp, bottom = 16.dp),
            )
        }
    }
}


/** Shown on Android 13+ when notifications are blocked; opens the system screen to allow them. */
@Composable
fun NotificationPermissionBanner() {
    val context = LocalContext.current
    if (android.os.Build.VERSION.SDK_INT < 33) return
    var granted by remember { mutableStateOf(true) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        onPauseOrDispose {}
    }
    if (granted) return
    androidx.compose.foundation.layout.Row(
        Modifier.padding(16.dp).fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(QtIcons.Notifications, null, tint = MaterialTheme.colorScheme.error)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text("Notifications are off", style = MaterialTheme.typography.titleSmall)
            Text("Allow them to see download progress", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = {
            context.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }) { Text("Allow") }
    }
}
