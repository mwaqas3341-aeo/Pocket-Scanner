package com.pocketscan.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.pocketscan.app.AppContainer
import com.pocketscan.app.PocketScanApp

@Composable
fun currentContainer(): AppContainer =
    (LocalContext.current.applicationContext as PocketScanApp).container

fun appContainer(context: Context): AppContainer =
    (context.applicationContext as PocketScanApp).container

/**
 * Builds a ViewModelProvider.Factory from a lambda that receives the container.
 *
 * Usage: `containerFactory<LibraryViewModel> { c -> LibraryViewModel(c.repository, c.context) }`
 *
 * The explicit type argument matters: the factory registers the initializer for
 * that exact ViewModel class.
 */
inline fun <reified VM : ViewModel> containerFactory(
    crossinline create: (AppContainer) -> VM
): ViewModelProvider.Factory = viewModelFactory {
    initializer {
        val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as? PocketScanApp
            ?: error("PocketScanApp application class not found")
        create(app.container)
    }
}
