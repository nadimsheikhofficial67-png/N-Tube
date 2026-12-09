package com.edureminder.quicktube.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edureminder.quicktube.core.designsystem.icon.QtIcons
import com.edureminder.quicktube.core.designsystem.res.Res
import com.edureminder.quicktube.core.designsystem.res.app_logo
import org.jetbrains.compose.resources.painterResource

/** The custom Apple-style cat logo painter shared across screens. */
@Composable
fun appLogoPainter() = painterResource(Res.drawable.app_logo)

/** Round icon button with press motion; 48dp touch target, 22dp glyph. */
@Composable
fun QtIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    container: Color = Color.Transparent,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(container)
            .pressable(enabled = enabled, scaleDown = 0.88f, bounded = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = if (enabled) tint else tint.copy(alpha = 0.38f), modifier = Modifier.size(iconSize))
    }
}

/** Screen header used across secondary screens: back, title, actions. */
@Composable
fun QtTopBar(
    title: String,
    onBack: (() -> Unit)?,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()
            .heightIn(min = 60.dp).padding(start = if (onBack != null) 6.dp else 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            QtIconButton(QtIcons.ArrowBack, "Back", onBack)
            Spacer(Modifier.width(6.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** Apple macOS Liquid Glass surface modifier: translucent frosted fill + top specular glass rim border. */
@Composable
fun Modifier.liquidGlass(
    radius: Dp = 22.dp,
    tint: Color = Color.Unspecified,
    elevated: Boolean = false,
): Modifier {
    val ex = LocalQtExtras.current
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(radius)
    val topFill = when {
        tint != Color.Unspecified -> tint.copy(alpha = if (ex.isDark) 0.24f else 0.18f)
        ex.isDark -> Color.White.copy(alpha = if (elevated) 0.13f else 0.085f)
        else -> Color.White.copy(alpha = if (elevated) 0.90f else 0.78f)
    }
    val bottomFill = when {
        tint != Color.Unspecified -> cs.surfaceContainerLow.copy(alpha = if (ex.isDark) 0.65f else 0.85f)
        ex.isDark -> Color.White.copy(alpha = if (elevated) 0.055f else 0.032f)
        else -> Color.White.copy(alpha = if (elevated) 0.72f else 0.58f)
    }
    val borderTop = when {
        tint != Color.Unspecified -> tint.copy(alpha = if (ex.isDark) 0.50f else 0.38f)
        ex.isDark -> Color.White.copy(alpha = if (elevated) 0.28f else 0.18f)
        else -> Color.White.copy(alpha = 0.95f)
    }
    val borderBottom = if (ex.isDark) Color.White.copy(alpha = 0.04f) else cs.outlineVariant.copy(alpha = 0.45f)
    return this
        .then(if (elevated) Modifier.shadow(12.dp, shape, ambientColor = ex.brandStart.copy(alpha = 0.25f), spotColor = ex.brandStart.copy(alpha = 0.28f)) else Modifier)
        .clip(shape)
        .background(Brush.verticalGradient(listOf(topFill, bottomFill)))
        .border(1.dp, Brush.verticalGradient(listOf(borderTop, borderBottom)), shape)
}

/** Primary call to action: Apple Liquid Glass gradient pill with specular rim and press motion. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    secondary: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val ex = LocalQtExtras.current
    val brand = ex.brand
    val content = when {
        !enabled -> cs.onSurfaceVariant
        secondary -> cs.onSurface
        else -> cs.onPrimary
    }
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .heightIn(min = 48.dp)
            .then(
                when {
                    !enabled -> Modifier.clip(shape).background(cs.surfaceContainerHigh.copy(alpha = 0.5f))
                    secondary -> Modifier.liquidGlass(radius = 50.dp, elevated = false)
                    else -> Modifier
                        .shadow(8.dp, shape, ambientColor = ex.brandStart.copy(alpha = 0.35f), spotColor = ex.brandStart.copy(alpha = 0.4f))
                        .clip(shape)
                        .background(brand)
                        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.08f))), shape)
                },
            )
            .pressable(enabled = enabled, scaleDown = 0.95f, haptic = true, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = content, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun Badge(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Box(
        modifier.clip(RoundedCornerShape(7.dp))
            .background(color.copy(alpha = 0.18f))
            .border(0.75.dp, color.copy(alpha = 0.35f), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

/** Rounded glass squircle with a tinted background and a coloured glyph (settings rows, menus). */
@Composable
fun IconTile(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary, size: Dp = 40.dp) {
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier.size(size).clip(shape)
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.26f), tint.copy(alpha = 0.10f))))
            .border(1.dp, Brush.verticalGradient(listOf(tint.copy(alpha = 0.45f), tint.copy(alpha = 0.12f))), shape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.55f)) }
}

/** Kept for older call sites; prefer [IconTile]. */
@Composable
fun IconCircle(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary) =
    IconTile(icon, modifier, tint)

/** Grouped Apple Liquid Glass container for lists of rows (settings-style cards). */
@Composable
fun QtCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).liquidGlass(radius = 24.dp),
    ) { content() }
}

/** Selectable Liquid Glass pill used for filters (library, search results). */
@Composable
fun QtChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val cs = MaterialTheme.colorScheme
    val ex = LocalQtExtras.current
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .height(36.dp)
            .then(
                if (selected) Modifier
                    .shadow(6.dp, shape, ambientColor = ex.brandStart.copy(alpha = 0.35f), spotColor = ex.brandStart.copy(alpha = 0.35f))
                    .clip(shape)
                    .background(ex.brand)
                    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.10f))), shape)
                else Modifier.liquidGlass(radius = 50.dp)
            )
            .pressable(scaleDown = 0.94f, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = if (selected) cs.onPrimary else cs.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) cs.onPrimary else cs.onSurface)
    }
}

@Composable
fun VSpace(h: Int) = Spacer(Modifier.height(h.dp))

@Composable
fun HSpace(w: Int) = Spacer(Modifier.width(w.dp))

/**
 * Space at the bottom that scrolling content must clear: on tab screens the floating bottom bar (plus mini player)
 * they scroll *behind*, and never less than the phone's navigation bar; on other screens the navigation bar (0 when
 * the mini player's space already covers it). Edge-to-edge lists add it as bottom content padding so their last item
 * stays reachable and visible.
 */
val LocalBottomBarHeight = androidx.compose.runtime.compositionLocalOf { 0.dp }

/**
 * Set to true by a tab screen that shows its own bar in place of the floating tab bar (e.g. selection actions).
 * The screen must set it back to false when it leaves that mode or the composition.
 */
val LocalBottomBarHidden = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.MutableState<Boolean>> {
    androidx.compose.runtime.mutableStateOf(false)
}
