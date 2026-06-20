package com.rajmaharjan.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rajmaharjan.ui.theme.IntercomTheme
import com.rajmaharjan.ui.viewmodel.IntercomViewModel

/**
 * Top-level Compose entry point (T9, DESIGN.md §4).
 *
 * Wraps the entire intercom UI in [IntercomTheme] and hosts the [SnackbarHost] that
 * [PairingHost] writes to (I4 carry-forward: snackbar announcements for Paired/Unpaired
 * events require the host state to live here so it is always mounted when Main is visible).
 *
 * Collects [IntercomViewModel.uiState] once via [collectAsStateWithLifecycle] and passes the
 * stable [IntercomViewModel.actions] instance straight through — actions are never re-created
 * per recomposition because the VM constructs them once.
 */
@Composable
fun IntercomApp(viewModel: IntercomViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    IntercomTheme {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                IntercomNavHost(
                    uiState = uiState,
                    pairingEvents = viewModel.pairingEvents,
                    actions = viewModel.actions,
                    snackbarHostState = snackbarHostState,
                )
            }
        }
    }
}
