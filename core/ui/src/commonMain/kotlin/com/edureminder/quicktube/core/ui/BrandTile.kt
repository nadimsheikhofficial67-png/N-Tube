package com.edureminder.quicktube.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edureminder.quicktube.core.designsystem.icon.BrandIcons

class BrandSpec(val icon: ImageVector?, val background: Brush, val tint: Color = Color.White)

/** Brand mark + colours for a site, looked up by name or URL. */
fun brandFor(nameOrUrl: String): BrandSpec? {
    val k = nameOrUrl.lowercase()
    return when {
        "youtube" in k || "youtu.be" in k -> BrandSpec(BrandIcons.YouTube, SolidColor(Color(0xFFFF0033)))
        "instagram" in k -> BrandSpec(
            BrandIcons.Instagram,
            Brush.linearGradient(listOf(Color(0xFFFEDA75), Color(0xFFFA7E1E), Color(0xFFD62976), Color(0xFF962FBF), Color(0xFF4F5BD5))),
        )
        "facebook" in k || "fb.watch" in k -> BrandSpec(BrandIcons.Facebook, SolidColor(Color(0xFF0866FF)))
        "tiktok" in k -> BrandSpec(BrandIcons.TikTok, Brush.linearGradient(listOf(Color(0xFF111111), Color(0xFF2B2B2B))))
        "twitter" in k || k == "x" || "x.com" in k || k.startsWith("twitter/x") -> BrandSpec(BrandIcons.X, SolidColor(Color(0xFF0F0F0F)))
        "whatsapp" in k || "status" in k -> BrandSpec(BrandIcons.WhatsApp, SolidColor(Color(0xFF25D366)))
        "dailymotion" in k -> BrandSpec(BrandIcons.Dailymotion, SolidColor(Color(0xFF0A0A0A)))
        "vimeo" in k -> BrandSpec(BrandIcons.Vimeo, SolidColor(Color(0xFF17D5FF)))
        // Bilibili's blue with its initial (no mark of its own here).
        "bilibili" in k || "b23.tv" in k -> BrandSpec(null, SolidColor(Color(0xFF00A1D6)))
        "soundcloud" in k -> BrandSpec(BrandIcons.SoundCloud, Brush.linearGradient(listOf(Color(0xFFFF8800), Color(0xFFFF3300))))
        "telegram" in k || "t.me" in k -> BrandSpec(BrandIcons.Telegram, SolidColor(Color(0xFF24A1DE)))
        "github" in k -> BrandSpec(BrandIcons.GitHub, SolidColor(Color(0xFF181717)))
        "google" in k -> BrandSpec(BrandIcons.Google, SolidColor(Color(0xFF4285F4)))
        "nstdio" in k || "n studio" in k || "website" in k -> BrandSpec(
            com.edureminder.quicktube.core.designsystem.icon.QtIcons.Public,
            Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFFA855F7))),
        )
        else -> null
    }
}

/** Rounded Apple Liquid Glass tile with the site's real logo and specular top highlight. */
@Composable
fun BrandTile(nameOrUrl: String, modifier: Modifier = Modifier, size: Dp = 52.dp, label: String = nameOrUrl) {
    val spec = brandFor(nameOrUrl)
    val shape = RoundedCornerShape(size * 0.30f)
    Box(
        modifier
            .size(size)
            .shadow(6.dp, shape, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.35f))
            .clip(shape)
            .background(spec?.background ?: SolidColor(MaterialTheme.colorScheme.primaryContainer))
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.26f), Color.Transparent, Color.Black.copy(alpha = 0.16f))
                )
            )
            .border(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.48f), Color.White.copy(alpha = 0.10f))),
                shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (spec?.icon != null) Icon(spec.icon, null, tint = spec.tint, modifier = Modifier.size(size * 0.5f))
        else Text(
            label.trim().take(1).uppercase(), color = spec?.tint ?: MaterialTheme.colorScheme.onPrimaryContainer,
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold,
        )
    }
}
