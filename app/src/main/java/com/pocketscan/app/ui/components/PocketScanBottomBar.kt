package com.pocketscan.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector

/** The three places the app can be: your scans, the toolbox, your account. */
enum class HomeTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    DRIVE("Drive", Icons.Filled.Cloud),
    TOOLS("Tools", Icons.Filled.Build),
    PROFILE("Profile", Icons.Filled.Person)
}

@Composable
fun PocketScanBottomBar(
    current: HomeTab,
    onSelect: (HomeTab) -> Unit
) {
    NavigationBar {
        HomeTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = current == tab,
                onClick = { if (current != tab) onSelect(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.label) }
            )
        }
    }
}
