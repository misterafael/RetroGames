package com.retrogames

import androidx.compose.runtime.Composable

// The public build intentionally compiles an empty destination: no beta UI or
// administrative copy is packaged in the public APK.
@Composable
internal fun BetaAdminScreen(onBack: () -> Unit) = Unit
