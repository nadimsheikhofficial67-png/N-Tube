package com.edureminder.quicktube.core.designsystem

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.edureminder.quicktube.core.designsystem.icon.QtIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class UserProfile(
    val id: String,
    val name: String,
    val colorIndex: Int = 0,
    val emoji: String = "",
    val photoPath: String? = null,
)

private val profileColors = listOf(
    Color(0xFF1D4ED8), Color(0xFF0F766E), Color(0xFF15803D), Color(0xFF92400E),
    Color(0xFFB91C1C), Color(0xFFBE185D), Color(0xFF6D28D9), Color(0xFF27272A),
)
private val profileEmojis = listOf("", "🎧", "🎮", "⚽", "🌙", "🎬", "🎨", "🐶", "🌱", "🔥", "✨", "🎵")

object LocalProfileStore {
    private const val PREFS = "n_tube_profiles"
    private const val KEY_LIST = "profiles_json"
    private const val KEY_ACTIVE = "active_id"

    private val _profiles = MutableStateFlow(listOf(UserProfile("default", "N Tube User", 7, "")))
    val profiles: StateFlow<List<UserProfile>> = _profiles.asStateFlow()

    private val _activeId = MutableStateFlow("default")
    val activeId: StateFlow<String> = _activeId.asStateFlow()

    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_LIST, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                val list = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    UserProfile(
                        id = o.optString("id", "p$i"),
                        name = o.optString("name", "Profile"),
                        colorIndex = o.optInt("color", 0),
                        emoji = o.optString("emoji", ""),
                        photoPath = o.optString("photo", "").takeIf { it.isNotBlank() && File(it).exists() },
                    )
                }
                if (list.isNotEmpty()) _profiles.value = list
            }
        }
        val act = prefs.getString(KEY_ACTIVE, null)
        if (act != null && _profiles.value.any { it.id == act }) _activeId.value = act
        else _activeId.value = _profiles.value.first().id
    }

    private fun save(context: Context) {
        val arr = JSONArray()
        _profiles.value.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("color", p.colorIndex)
                put("emoji", p.emoji)
                put("photo", p.photoPath.orEmpty())
            })
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_LIST, arr.toString()).putString(KEY_ACTIVE, _activeId.value).apply()
    }

    fun select(context: Context, id: String) {
        _activeId.value = id
        save(context)
    }

    fun upsert(context: Context, profile: UserProfile) {
        val cur = _profiles.value.toMutableList()
        val idx = cur.indexOfFirst { it.id == profile.id }
        if (idx >= 0) cur[idx] = profile else if (cur.size < 5) cur.add(profile)
        _profiles.value = cur
        _activeId.value = profile.id
        save(context)
    }

    fun delete(context: Context, id: String) {
        if (_profiles.value.size <= 1) return
        val cur = _profiles.value.filterNot { it.id == id }
        _profiles.value = cur
        if (_activeId.value == id) _activeId.value = cur.first().id
        save(context)
    }

    fun copyPhotoToInternal(context: Context, uri: Uri, profileId: String): String? = runCatching {
        val dir = File(context.filesDir, "profiles").apply { mkdirs() }
        val out = File(dir, "avatar_${profileId}_${System.currentTimeMillis()}.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }
        out.absolutePath.takeIf { out.exists() && out.length() > 0 }
    }.getOrNull()
}

@Composable
private fun ProfileAvatarGraphic(profile: UserProfile, size: Dp) {
    val bmp = remember(profile.photoPath) {
        profile.photoPath?.let { path ->
            runCatching { android.graphics.BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    val bg = profileColors[profile.colorIndex.coerceIn(0, profileColors.lastIndex)]
    Box(
        Modifier.size(size).clip(CircleShape).background(bg).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bmp != null -> Image(bmp, profile.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            profile.emoji.isNotBlank() -> Text(profile.emoji, fontSize = (size.value * 0.48f).sp)
            else -> Text(
                profile.name.trim().take(1).uppercase().ifBlank { "N" },
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.44f).sp,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
actual fun LocalProfileAvatarButton(modifier: Modifier, size: Dp) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { LocalProfileStore.init(context) }
    val profiles by LocalProfileStore.profiles.collectAsStateWithLifecycle()
    val activeId by LocalProfileStore.activeId.collectAsStateWithLifecycle()
    val active = profiles.firstOrNull { it.id == activeId } ?: profiles.first()

    var showSheet by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<UserProfile?>(null) }

    Box(modifier.pressable(scaleDown = 0.9f, onClick = { showSheet = true })) {
        ProfileAvatarGraphic(active, size)
    }

    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false; editing = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            val editTarget = editing
            if (editTarget == null) {
                // Profiles Switcher Sheet (Screenshots 7 & 8)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Profiles", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    profiles.forEach { p ->
                        val isCur = p.id == active.id
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(if (isCur) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow)
                                .clickable { LocalProfileStore.select(context, p.id); showSheet = false }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProfileAvatarGraphic(p, 44.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(p.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                if (isCur) Text("In use", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            TextButton(onClick = { editing = p }) { Text("Edit") }
                        }
                    }
                    if (profiles.size < 5) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .clickable {
                                    editing = UserProfile("p_${System.currentTimeMillis()}", "", colorIndex = profiles.size % profileColors.size)
                                }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(QtIcons.Add, null, modifier = Modifier.size(22.dp))
                            Text("Add profile (${profiles.size} of 5)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            } else {
                // Edit / Create Profile Sheet with Gallery Photo Picker (Screenshots 5 & 6)
                var name by remember(editTarget.id) { mutableStateOf(editTarget.name) }
                var colorIdx by remember(editTarget.id) { mutableIntStateOf(editTarget.colorIndex) }
                var emoji by remember(editTarget.id) { mutableStateOf(editTarget.emoji) }
                var photoPath by remember(editTarget.id) { mutableStateOf(editTarget.photoPath) }
                val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                    if (uri != null) {
                        val saved = LocalProfileStore.copyPhotoToInternal(context, uri, editTarget.id)
                        if (saved != null) { photoPath = saved; emoji = "" }
                    }
                }
                val preview = UserProfile(editTarget.id, name.ifBlank { "N Tube" }, colorIdx, emoji, photoPath)
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 600.dp).verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp).padding(bottom = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        QtIconButton(QtIcons.ArrowBack, "Back", { editing = null })
                        Text("Edit profile", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (profiles.size > 1 && profiles.any { it.id == editTarget.id }) {
                            TextButton(onClick = {
                                LocalProfileStore.delete(context, editTarget.id)
                                editing = null
                            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.pressable(scaleDown = 0.94f, onClick = { photoPicker.launch("image/*") })) {
                        ProfileAvatarGraphic(preview, 84.dp)
                    }
                    TextButton(onClick = { photoPicker.launch("image/*") }) {
                        Text("Choose photo from Gallery")
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                    Text("Color", style = MaterialTheme.typography.labelLarge, modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        profileColors.forEachIndexed { idx, c ->
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).background(c)
                                    .border(if (colorIdx == idx) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    .clickable { colorIdx = idx; photoPath = null },
                            )
                        }
                    }
                    Text("Emoji", style = MaterialTheme.typography.labelLarge, modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp))
                    profileEmojis.chunked(6).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            row.forEach { em ->
                                Box(
                                    Modifier.size(44.dp).clip(CircleShape)
                                        .background(if (emoji == em && photoPath == null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .clickable { emoji = em; photoPath = null },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(em.ifBlank { "Aa" }, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            val cleanName = name.trim().ifBlank { "N Tube User" }
                            LocalProfileStore.upsert(context, UserProfile(editTarget.id, cleanName, colorIdx, emoji, photoPath))
                            Toast.makeText(context, "Profile saved!", Toast.LENGTH_SHORT).show()
                            editing = null
                            showSheet = false
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(50),
                    ) { Text("Save", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
