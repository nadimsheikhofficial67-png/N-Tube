package com.edureminder.quicktube.feature.browser

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.edureminder.quicktube.core.common.Urls
import com.edureminder.quicktube.core.designsystem.LocalBottomBarHeight
import com.edureminder.quicktube.core.designsystem.QtIconButton
import com.edureminder.quicktube.core.designsystem.QtTopBar
import com.edureminder.quicktube.core.designsystem.appLogoPainter
import com.edureminder.quicktube.core.designsystem.icon.QtIcons
import com.edureminder.quicktube.core.designsystem.liquidGlass
import com.edureminder.quicktube.core.designsystem.pressable
import com.edureminder.quicktube.core.ui.BrandTile
import com.edureminder.quicktube.core.ui.ConfirmDialog
import com.edureminder.quicktube.core.ui.EmptyBox
import com.edureminder.quicktube.core.ui.brandFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import java.text.DateFormat
import java.util.Date

@Composable
fun SiteIcon(name: String, url: String = name) {
    BrandTile(if (brandFor(name) != null) name else url, size = 46.dp, label = name)
}

/**
 * Minimal Apple iOS Monochrome Browser Hub:
 * Cat Logo with animated auto-hiding title, compact Privacy Shield (Private DNS) + Free VPN bar,
 * Search/URL bar, clean Speed Dial, and Recent Visits.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SitesScreen(
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onHistory: () -> Unit,
    onBookmarks: () -> Unit = onHistory,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm = koinViewModel<SitesViewModel>()
    val sites by vm.sites.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val shield by PrivacyShieldManager.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { PrivacyShieldManager.init(context) }

    var showBrandName by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(2400)
        showBrandName = false
    }

    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var showDnsSheet by remember { mutableStateOf(false) }
    var showVpnSheet by remember { mutableStateOf(false) }

    fun submitQuery() {
        val t = query.trim()
        if (t.isEmpty()) return
        val target = if (Urls.looksLikeUrl(t)) Urls.normalize(t) else Urls.googleSearch(t)
        query = ""
        onOpen(target)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = 28.dp + LocalBottomBarHeight.current
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Minimal Monochrome Top Bar: Cat Logo (+ auto-hiding name) + Saved/History/Add icons
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.clip(RoundedCornerShape(12.dp)).clickable { showBrandName = !showBrandName },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            appLogoPainter(),
                            "N Downloader",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    AnimatedVisibility(
                        visible = showBrandName,
                        enter = fadeIn() + expandHorizontally(),
                        exit = fadeOut() + shrinkHorizontally()
                    ) {
                        Text(
                            "N Tube",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                QtIconButton(QtIcons.Bookmark, "Saved", onBookmarks)
                QtIconButton(QtIcons.History, "History", onHistory)
                QtIconButton(QtIcons.Add, "Add Shortcut", { adding = true })
            }
        }

        // Clean Monochrome Search / URL Bar
        item(key = "search_bar") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .liquidGlass(radius = 25.dp, elevated = true)
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    QtIcons.Search,
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
                Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            "Search Google or enter URL",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submitQuery() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface)
                        .pressable(scaleDown = 0.9f, onClick = { submitQuery() }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        QtIcons.ChevronRight,
                        "Go",
                        tint = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Single Compact Monochrome Pill Row: Private DNS + Free VPN (clean, zero clutter)
        item(key = "shield_vpn_row") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Private DNS Pill
                Row(
                    Modifier
                        .weight(1f)
                        .height(52.dp)
                        .liquidGlass(radius = 18.dp, elevated = false)
                        .pressable(scaleDown = 0.97f, onClick = { showDnsSheet = true })
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        QtIcons.Lock, null,
                        tint = if (shield.dns == PrivateDnsProvider.OFF) MaterialTheme.colorScheme.onSurfaceVariant else Color(
                            0xFF10B981
                        ),
                        modifier = Modifier.size(18.dp),
                    )
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(
                            if (shield.dns == PrivateDnsProvider.OFF) "DNS Off" else shield.dns.title.substringBefore(" "),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(
                            "${shield.blockedCount} blocked",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }

                // Free VPN Pill
                Row(
                    Modifier
                        .weight(1f)
                        .height(52.dp)
                        .liquidGlass(radius = 18.dp, elevated = false)
                        .pressable(scaleDown = 0.97f, onClick = { showVpnSheet = true })
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (shield.vpnConnecting) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else {
                        Icon(
                            QtIcons.Public, null,
                            tint = if (shield.vpnConnected) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(
                            when {
                                shield.vpnConnecting -> "Connecting…"
                                shield.vpnConnected -> "VPN ${shield.vpnRegion.flag} ${shield.vpnRegion.code}"
                                else -> "Free VPN"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(
                            if (shield.vpnConnected) "Connected" else "20 regions",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (shield.vpnConnected) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // SPEED DIAL section
        item(key = "speed_dial") {
            Column(Modifier.padding(top = 4.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "SPEED DIAL",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "Add +",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.clickable { adding = true })
                }
                LazyRow(
                    Modifier.fillMaxWidth().liquidGlass(radius = 20.dp, elevated = false).padding(vertical = 12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(sites.take(10), key = { it.id }) { s ->
                        Column(
                            Modifier.width(60.dp).clip(RoundedCornerShape(14.dp))
                                .pressable(scaleDown = 0.92f, onClick = { onOpen(s.url) }),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            SiteIcon(s.name, s.url)
                            Text(
                                s.name,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        // RECENT VISITS section
        if (history.isNotEmpty()) {
            item(key = "recent_header") {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "RECENT VISITS",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "See all",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.clickable(onClick = onHistory)
                    )
                }
            }
            items(history.take(5), key = { "hist_${it.id}" }) { h ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .liquidGlass(radius = 16.dp, elevated = false)
                        .pressable(scaleDown = 0.98f, onClick = { onOpen(h.url) })
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrandTile(h.url, size = 36.dp, label = h.title)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            h.title.ifBlank { Urls.host(h.url).orEmpty() },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            Urls.host(h.url).orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    Icon(
                        QtIcons.ChevronRight,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    // Glitch-free Scrollable Private DNS Bottom Sheet
    if (showDnsSheet) {
        val green = Color(0xFF10B981)
        ModalBottomSheet(
            onDismissRequest = { showDnsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp).padding(bottom = 28.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Private DNS", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "${shield.blockedCount} trackers & ads blocked",
                            style = MaterialTheme.typography.labelMedium,
                            color = green
                        )
                    }
                    QtIconButton(QtIcons.Close, "Close", { showDnsSheet = false })
                }
                PrivateDnsProvider.entries.forEach { p ->
                    val selected = shield.dns == p
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) green.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable {
                                PrivacyShieldManager.selectDns(context, p)
                                showDnsSheet = false
                                Toast.makeText(context, "Private DNS: ${p.title}", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = {
                                PrivacyShieldManager.selectDns(context, p)
                                showDnsSheet = false
                            },
                            colors = RadioButtonDefaults.colors(selectedColor = green),
                        )
                        Column(Modifier.weight(1f).padding(start = 6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(p.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    p.badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.clip(RoundedCornerShape(50))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                            Text(
                                p.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Glitch-free 13-Country Free Browser VPN Sheet
    if (showVpnSheet) {
        val accent = Color(0xFF10B981)
        ModalBottomSheet(
            onDismissRequest = { showVpnSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp).padding(bottom = 28.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Free Browser VPN",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (shield.vpnConnected) "Connected · ${shield.vpnEndpoint}" else "Pick a free server for the in-app browser",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (shield.vpnConnected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (shield.vpnConnected) {
                        TextButton(onClick = {
                            scope.launch {
                                PrivacyShieldManager.disconnectFreeVpn(); showVpnSheet = false
                            }
                        }) {
                            Text("Disconnect", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                HorizontalDivider()
                VpnRegion.entries.forEach { region ->
                    val selected = shield.vpnRegion == region && shield.vpnConnected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) accent.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable {
                                showVpnSheet = false
                                scope.launch {
                                    val ok = PrivacyShieldManager.connectFreeVpn(region)
                                    Toast.makeText(
                                        context,
                                        if (ok) "Connected to ${region.label}!" else "Server busy — try Fastest Free Server",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(region.flag, fontSize = 20.sp)
                        Text(
                            region.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f).padding(start = 12.dp)
                        )
                        if (selected) Text(
                            "Connected",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    if (adding) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add shortcut") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(
                        url,
                        { url = it },
                        label = { Text("Address") },
                        singleLine = true,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && Urls.looksLikeUrl(url), onClick = {
                    vm.add(name.trim(), Urls.normalize(url)); adding = false
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun HistoryScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val vm = koinViewModel<SitesViewModel>()
    val history by vm.history.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    Scaffold(topBar = {
        QtTopBar("History", onBack) {
            if (history.isNotEmpty()) TextButton(onClick = {
                confirm = true
            }) { Text("Clear all") }
        }
    }) { pad ->
        if (history.isEmpty()) EmptyBox(
            "No browsing history",
            modifier = Modifier.fillMaxSize().padding(pad),
            icon = QtIcons.History
        )
        else LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            items(history, key = { it.id }) { h ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(h.url) }.padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(h.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            Urls.host(h.url).orEmpty() + " · " + DateFormat.getDateTimeInstance(
                                DateFormat.SHORT,
                                DateFormat.SHORT
                            ).format(Date(h.visitedAt)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    QtIconButton(QtIcons.Close, "Remove", { vm.deleteHistory(h.id) })
                }
            }
        }
    }
    if (confirm) ConfirmDialog(
        "Clear history?",
        "All browsing history will be removed.",
        "Clear",
        { vm.clearHistory() },
        { confirm = false })
}

@Composable
fun BookmarksScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val vm = koinViewModel<SitesViewModel>()
    val list by vm.bookmarks.collectAsStateWithLifecycle()
    Scaffold(topBar = { QtTopBar("Saved", onBack) }) { pad ->
        if (list.isEmpty()) EmptyBox(
            "Nothing saved yet",
            "Use “Save page” or “Watch later” to keep pages here",
            Modifier.fillMaxSize().padding(pad)
        )
        else LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            items(list, key = { it.id }) { b ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(b.url) }.padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(b.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            Urls.host(b.url).orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    QtIconButton(QtIcons.Close, "Remove", { vm.removeBookmark(b.url) })
                }
            }
        }
    }
}
