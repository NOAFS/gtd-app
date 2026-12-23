// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Screen(val title: String) { TODAY(Texts.TODAY), NEXT(Texts.NEXT), INBOX(Texts.INBOX) }

/** Offers to undo what has just been done. */
typealias OfferUndo = (message: String, undo: () -> Unit) -> Unit

@Composable
fun App(
    store: AppStore,
    capturing: Boolean,
    onCapturing: (Boolean) -> Unit,
    /** Capture opened from outside the app closes the app too, to go back to what one was doing. */
    onCaptureClosed: () -> Unit = {},
) {
    var screen by rememberSaveable { mutableStateOf(Screen.TODAY) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val offerUndo: OfferUndo = { message, undo ->
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, Texts.UNDO, duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
    LaunchedEffect(store) {
        while (true) {
            store.refreshDay()
            delay(60_000)
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (capturing) {
            CaptureScreen(store) {
                onCapturing(false)
                onCaptureClosed()
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbar) },
                floatingActionButton = {
                    FloatingActionButton(
                        onClick = { onCapturing(true) },
                        modifier = Modifier.semantics { contentDescription = Texts.CAPTURE },
                    ) { PlusIcon() }
                },
                bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        for (s in Screen.entries) {
                            NavigationBarItem(
                                selected = s == screen,
                                onClick = { screen = s },
                                icon = {
                                    val waiting = store.data.captures.size
                                    if (s == Screen.INBOX && waiting > 0) {
                                        BadgedBox({
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                            ) { Text("$waiting") }
                                        }) { ScreenIcon(s) }
                                    } else {
                                        ScreenIcon(s)
                                    }
                                },
                                label = { Text(s.title) },
                            )
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    when (screen) {
                        Screen.TODAY -> TodayScreen(store, offerUndo, goToNext = { screen = Screen.NEXT })
                        Screen.NEXT -> NextScreen(store, offerUndo)
                        Screen.INBOX -> InboxScreen(store, offerUndo)
                    }
                }
            }
        }
    }
}
