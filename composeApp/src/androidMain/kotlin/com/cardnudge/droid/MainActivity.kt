package com.cardnudge.droid

import android.content.ComponentCallbacks2
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.remember
import com.cardnudge.platform.AndroidFiles
import com.cardnudge.platform.CardArtImages
import com.cardnudge.ui.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AndroidFiles.init(this)
        setContent {
            // Scoped to this Activity's composition, so it is released with the Activity.
            val platform = remember { AndroidPlatform(this) }
            App(platform)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Decoded card pictures are cheap to reload from disk, so give them back first.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) CardArtImages.trimMemory()
    }
}
