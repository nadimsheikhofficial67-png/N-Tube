package com.edureminder.quicktube.feature.settings

import com.edureminder.quicktube.core.ui.readableWidth
import kotlinx.coroutines.launch
import com.edureminder.quicktube.core.designsystem.LocalBottomBarHeight
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.edureminder.quicktube.core.designsystem.LocalQtExtras
import com.edureminder.quicktube.core.designsystem.QtCard
import com.edureminder.quicktube.core.designsystem.icon.BrandIcons
import com.edureminder.quicktube.core.designsystem.icon.QtIcons
import com.edureminder.quicktube.core.designsystem.pressable
import com.edureminder.quicktube.core.model.ThemeMode
import org.koin.compose.viewmodel.koinViewModel

class SettingsActions(
    val downloadSettings: () -> Unit,
    val playerSettings: () -> Unit,
    val notificationSettings: () -> Unit,
    val theme: () -> Unit,
    val recycleBin: () -> Unit,
    val deletedHistory: () -> Unit,
    val statusSaver: () -> Unit,
    val vault: () -> Unit,
    val storageClean: () -> Unit,
    val largeFiles: () -> Unit,
    val appManager: () -> Unit,
    val region: () -> Unit,
    val about: () -> Unit,
)

private val Blue = Color(0xFF4C8DFF)
private val Orange = Color(0xFFFF8A3D)
private val Purple = Color(0xFF9B7BFF)
private val Green = Color(0xFF2FCB7A)
private val Pink = Color(0xFFFF5C93)
private val Teal = Color(0xFF1FC8C8)
private val Amber = Color(0xFFFFB020)

@Composable
fun SettingsScreen(actions: SettingsActions) {
    val vm = koinViewModel<SettingsViewModel>()
    val s by vm.settings.collectAsStateWithLifecycle()
    val trash by vm.trashCount.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val updates = org.koin.compose.koinInject<com.edureminder.quicktube.core.update.UpdateManager>()
    val updateState by updates.state.collectAsStateWithLifecycle()
    val backup = org.koin.compose.koinInject<com.edureminder.quicktube.core.data.BackupManager>()
    val backupScope = androidx.compose.runtime.rememberCoroutineScope()
    var showDonations by remember { mutableStateOf(false) }
    val backupOut = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        backupScope.launch {
            val ok = runCatching {
                val text = backup.export()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }
            }.isSuccess
            android.widget.Toast.makeText(context, if (ok) "Backup saved" else "Couldn't save the backup", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val backupIn = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        backupScope.launch {
            val r = runCatching {
                val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                }
                backup.import(text)
            }
            android.widget.Toast.makeText(
                context, r.fold({ "Restored: " + it.summary() }, { it.message?.takeIf { m -> "QuickTube" in m || "N Tube" in m } ?: "That file isn't an N Tube backup" }),
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }
    val updateSummary = when (updateState) {
        is com.edureminder.quicktube.core.update.UpdateState.Checking -> "Checking…"
        is com.edureminder.quicktube.core.update.UpdateState.UpToDate -> "You're on the latest version"
        is com.edureminder.quicktube.core.update.UpdateState.Failed -> "Couldn't check. Tap to try again"
        is com.edureminder.quicktube.core.update.UpdateState.Downloading -> (updateState as com.edureminder.quicktube.core.update.UpdateState.Downloading)
            .let { d -> "Downloading update… " + if (d.total > 0) "${d.bytes * 100 / d.total}%" else "" }
        is com.edureminder.quicktube.core.update.UpdateState.Installing -> "Installing update…"
        else -> "Version ${appVersion(context)}"
    }
    LazyColumn(Modifier.fillMaxSize().readableWidth().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp + LocalBottomBarHeight.current)) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 24.dp, top = 18.dp, bottom = 6.dp))
        }
        item { AppearanceBanner(onClick = actions.theme) }
        item { IosEmojiPackCard() }
        item { GroupLabel("General") }
        item {
            QtCard {
                NavRow(QtIcons.Download, "Download settings", "Path, speed limit, tasks", tint = Blue, onClick = actions.downloadSettings)
                RowDivider()
                NavRow(QtIcons.PlayCircle, "Player", "Resume, history, gestures, picture-in-picture", tint = Green, onClick = actions.playerSettings)
                RowDivider()
                NavRow(QtIcons.Notifications, "Notification settings", tint = Orange, onClick = actions.notificationSettings)
                RowDivider()
                NavRow(QtIcons.Palette, "Appearance", trailing = when (s.themeMode) {
                    ThemeMode.SYSTEM -> "System"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark"
                }, tint = Purple, onClick = actions.theme)
                RowDivider()
                NavRow(QtIcons.Public, "Content region", trailing = s.contentRegion.ifBlank { "Auto" }, tint = Teal, onClick = actions.region)
                RowDivider()
                SwitchRow("Recommended on home", "Show videos picked for you (or trending) on the Download tab", s.showTrending, QtIcons.TrendingUp) { v ->
                    vm.update { it.copy(showTrending = v) }
                }
            }
        }
        item { GroupLabel("Download tools") }
        item {
            QtCard {
                NavRow(QtIcons.RestoreFromTrash, "Recover deleted files", trailing = if (trash > 0) "$trash" else null, tint = Green, onClick = actions.recycleBin)
                RowDivider()
                NavRow(QtIcons.History, "Deleted downloads", "Download again anything no longer on this phone", tint = Blue, onClick = actions.deletedHistory)
                RowDivider()
                NavRow(BrandIcons.WhatsApp, "WhatsApp status saver", tint = Color(0xFF25D366), onClick = actions.statusSaver)
                RowDivider()
                NavRow(QtIcons.Lock, "Vault", "Hide private files behind a PIN", tint = Pink, onClick = actions.vault)
            }
        }
        item { GroupLabel("Phone clean") }
        item {
            QtCard {
                NavRow(QtIcons.CleaningServices, "Storage clean", "Temporary files, cache and leftovers", tint = Teal, onClick = actions.storageClean)
                RowDivider()
                NavRow(QtIcons.FolderZip, "Large files clean", "Find big videos, music and photos", tint = Amber, onClick = actions.largeFiles)
                RowDivider()
                NavRow(QtIcons.Apps, "App uninstaller", tint = Purple, onClick = actions.appManager)
            }
        }
        item { GroupLabel("Privacy") }
        item {
            QtCard {
                SwitchRow(
                    "Share crash reports & usage", "Anonymous: never URLs, titles, searches or files. See PRIVACY.md",
                    s.analyticsEnabled, QtIcons.Shield,
                ) { v -> vm.update { it.copy(analyticsEnabled = v) } }
            }
        }
        // Moving to another phone or reinstalling: subscriptions, history, playlists, watch later and settings in one file.
        item { GroupLabel("Backup & restore") }
        item {
            QtCard {
                NavRow(QtIcons.Download, "Back up to a file", "Export subscriptions, watch history, playlists & settings") {
                    backupOut.launch("n-tube-backup-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".json")
                }
                RowDivider()
                NavRow(QtIcons.Restore, "Restore from a file", "Restore your subscriptions, history & settings after reinstall") {
                    backupIn.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                }
            }
        }
        item { GroupLabel("Info") }
        item {
            QtCard {
                NavRow(QtIcons.Favorite, "Support & Donations", "bKash, Rocket, Prime Bank, Card & Crypto", tint = Color(0xFFE2136E)) {
                    showDonations = true
                }
                RowDivider()
                NavRow(QtIcons.Feedback, "Feedback", tint = Orange) {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                        .putExtra(Intent.EXTRA_SUBJECT, "N Tube feedback"), "Send feedback"))
                }
                RowDivider()
                NavRow(QtIcons.Share, "Share N Tube", tint = Green) {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(
                        Intent.EXTRA_TEXT, "Watch & download videos, stories & music with N Tube: https://n-downloader-admin.vercel.app",
                    ), "Share N Tube"))
                }
                RowDivider()
                NavRow(QtIcons.Downloading, "Check for updates", updateSummary, tint = Teal) { updates.checkOrShow() }
                RowDivider()
                NavRow(QtIcons.Info, "About", trailing = "v" + appVersion(context), tint = Blue, onClick = actions.about)
            }
        }
    }
    if (showDonations) {
        SupportDonationsSheet(onDismiss = { showDonations = false })
    }
}

@Composable
private fun IosEmojiPackCard() {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val state by com.edureminder.quicktube.core.designsystem.IosEmojiPack.state.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.edureminder.quicktube.core.designsystem.IosEmojiInstaller.init(context)
    }
    QtCard(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("iOS 26.4 Emoji Pack  😍🔥✨", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            state.downloading -> "Downloading Apple Emojis… ${(state.progress * 100).toInt()}%"
                            state.installed && state.enabled -> "Applied across the whole app · 30 MB"
                            state.installed -> "Downloaded · toggle on to apply"
                            state.error != null -> state.error!!
                            else -> "1-click download & apply iOS 26.4 emojis everywhere"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.installed && !state.downloading) {
                    androidx.compose.material3.Switch(
                        checked = state.enabled,
                        onCheckedChange = { on ->
                            com.edureminder.quicktube.core.designsystem.IosEmojiInstaller.setEnabled(context, on)
                            android.widget.Toast.makeText(context, if (on) "iOS 26.4 Emojis applied!" else "System emojis restored", android.widget.Toast.LENGTH_SHORT).show()
                        },
                    )
                } else if (!state.downloading) {
                    androidx.compose.material3.TextButton(onClick = {
                        scope.launch {
                            val ok = com.edureminder.quicktube.core.designsystem.IosEmojiInstaller.downloadAndApply(context)
                            android.widget.Toast.makeText(context, if (ok) "iOS 26.4 Emojis applied everywhere!" else "Download failed — check internet", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Text("Download & Apply")
                    }
                }
            }
            if (state.downloading) {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun AppearanceBanner(onClick: () -> Unit) {
    val ex = LocalQtExtras.current
    Row(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(ex.brand)
            .pressable(scaleDown = 0.98f, onClick = onClick).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Make it yours", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimary)
            Text("Pick a colour theme, dark or light", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f))
        }
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            Icon(QtIcons.Palette, null, tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

fun appVersion(context: android.content.Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SupportDonationsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    fun copyText(label: String, value: String) {
        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
        android.widget.Toast.makeText(context, "$label copied!", android.widget.Toast.LENGTH_SHORT).show()
    }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Color(0xFFE2136E).copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(QtIcons.Favorite, null, tint = Color(0xFFE2136E), modifier = Modifier.size(28.dp))
                }
                Text(
                    "Support N Tube Development",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Text(
                    "If N Tube is useful to you, you can support the developer via Mobile Banking, Bank Transfer, Card, or Crypto below. Tap any item to copy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                )
            }

            DonationSectionHeader("MOBILE BANKING (BANGLADESH)")
            DonationCopyCard(
                badgeText = "bKash",
                badgeColor = Color(0xFFE2136E),
                subtitle = "BKASH · PERSONAL",
                title = "01705020343",
                detail = "Send Money · Tap to copy number",
                onCopy = { copyText("bKash number", "01705020343") },
            )
            DonationCopyCard(
                badgeText = "Rocket",
                badgeColor = Color(0xFF8C3494),
                subtitle = "ROCKET · PERSONAL (DBBL)",
                title = "01705020343",
                detail = "Send Money · Tap to copy number",
                onCopy = { copyText("Rocket number", "01705020343") },
            )

            DonationSectionHeader("BANK & CARD")
            DonationCopyCard(
                badgeText = "PB",
                badgeColor = Color(0xFF007A3D),
                subtitle = "PRIME BANK PLC · BANGLADESH",
                title = "2151215030042",
                detail = "MD NADIM MAHMUD · Joydebpur Branch, Gazipur · SWIFT: PRBLBDDH",
                onCopy = { copyText("Prime Bank Account", "2151215030042") },
            )
            DonationCopyCard(
                badgeText = "MC",
                badgeColor = Color(0xFFEB001B),
                subtitle = "MASTERCARD",
                title = "5399 0021 0378 3258",
                detail = "Card Holder: MD NADIM MAHMUD",
                onCopy = { copyText("Mastercard Number", "5399002103783258") },
            )

            DonationSectionHeader("CRYPTOCURRENCY")
            DonationCopyCard(
                badgeText = "BTC",
                badgeColor = Color(0xFFF7931A),
                subtitle = "BTC · BITCOIN",
                title = "Bitcoin",
                detail = "16i7ChJPdxKZP1gMWgH3kofA6QRyuLmvUV",
                onCopy = { copyText("Bitcoin (BTC) address", "16i7ChJPdxKZP1gMWgH3kofA6QRyuLmvUV") },
            )
            DonationCopyCard(
                badgeText = "TRC",
                badgeColor = Color(0xFF26A17B),
                subtitle = "USDT · TRON (TRC-20)",
                title = "USDT (TRC-20)",
                detail = "TWTKUMB4KsEEZXMZTXhU7wJ5kg8hzgf99i",
                onCopy = { copyText("USDT (TRC-20) address", "TWTKUMB4KsEEZXMZTXhU7wJ5kg8hzgf99i") },
            )
            DonationCopyCard(
                badgeText = "ERC",
                badgeColor = Color(0xFF627EEA),
                subtitle = "USDT · ETHEREUM (ERC-20)",
                title = "USDT (ERC-20)",
                detail = "0x94aa7a55997bb49c83e0066837f8e16fac4d8423",
                onCopy = { copyText("USDT (ERC-20) address", "0x94aa7a55997bb49c83e0066837f8e16fac4d8423") },
            )
        }
    }
}

@Composable
private fun DonationSectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        color = Color(0xFFE2136E),
        modifier = Modifier.padding(top = 8.dp, start = 4.dp),
    )
}

@Composable
private fun DonationCopyCard(
    badgeText: String,
    badgeColor: Color,
    subtitle: String,
    title: String,
    detail: String,
    onCopy: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .pressable(scaleDown = 0.98f, onClick = onCopy)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(badgeColor),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                badgeText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 1,
            )
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        Icon(
            QtIcons.ContentCopy,
            "Copy",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}
