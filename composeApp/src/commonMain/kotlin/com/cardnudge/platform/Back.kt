package com.cardnudge.platform

import androidx.compose.runtime.Composable

/** System back (Android) closes the current view while [enabled]. iOS has no back button, so it does nothing there. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
