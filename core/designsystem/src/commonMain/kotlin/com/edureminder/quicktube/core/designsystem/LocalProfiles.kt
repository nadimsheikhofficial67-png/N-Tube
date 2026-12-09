package com.edureminder.quicktube.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Circular user profile avatar button shown in Home & Music headers; tapping opens the Local Profiles & Edit Profile sheet. */
@Composable
expect fun LocalProfileAvatarButton(modifier: Modifier = Modifier, size: Dp = 34.dp)
