package com.pocketscan.app

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.pocketscan.app.data.AppearancePreferences
import com.pocketscan.app.ui.nav.PocketScanNavHost
import com.pocketscan.app.ui.theme.PocketScanTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // One source of truth for light/dark: the user's choice in Profile, or the phone's
            // setting when they have not made one.
            val container = (application as PocketScanApp).container
            val mode by container.appearance.mode.collectAsStateWithLifecycle()
            val dark = when (mode) {
                AppearancePreferences.Mode.LIGHT -> false
                AppearancePreferences.Mode.DARK -> true
                AppearancePreferences.Mode.SYSTEM ->
                    androidx.compose.foundation.isSystemInDarkTheme()
            }

            PocketScanTheme(darkTheme = dark) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    PocketScanNavHost()
                }
            }
        }
    }
}
