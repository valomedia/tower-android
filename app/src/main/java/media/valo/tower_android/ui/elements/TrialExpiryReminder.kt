/******************************************************************************
 * Copyright (c) 2026 valo.media GmbH                                         *
 * All rights reserved.                                                       *
 *                                                                            *
 * This program is free software: you can redistribute it and/or modify       *
 * it under the terms of the GNU Affero General Public License as             *
 * published by the Free Software Foundation, either version 3 of the         *
 * License, or (at your option) any later version.                            *
 *                                                                            *
 * This program is distributed in the hope that it will be useful,            *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of             *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the              *
 * GNU Affero General Public License for more details.                        *
 *                                                                            *
 * You should have received a copy of the GNU Affero General Public License   *
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.     *
 ******************************************************************************/

package media.valo.tower_android.ui.elements

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import media.valo.tower_android.ui.TrialExpiryViewModel
import media.valo.tower_android.ui.routes.closed.ClosedScreen
import media.valo.tower_android.ui.routes.home.HomeScreen
import media.valo.tower_android.ui.routes.news.NewsScreen
import media.valo.tower_android.ui.routes.pricing.navigateToPricing
import media.valo.tower_android.ui.theme.TowerTheme

/** Root-level presentation, deliberately excluded from calls, PiP and required startup screens. */
@Composable
fun TrialExpiryReminder(
    navController: NavController,
    viewModel: TrialExpiryViewModel = hiltViewModel()
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val entry by navController.currentBackStackEntryAsState()
    var showNotice by remember { mutableStateOf(false) }

    LaunchedEffect(lifecycleOwner, viewModel) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.onForeground()
            try {
                viewModel.showNotice.collect { showNotice = it }
            } finally {
                showNotice = false
            }
        }
    }

    if (showNotice && entry?.destination.canShowTrialExpiryNotice()) {
        TrialExpiryDialog(
            onDismiss = viewModel::dismissNotice,
            onViewSubscriptions = {
                viewModel.dismissNotice()
                navController.navigateToPricing()
            }
        )
    }
}

// Use an allowlist so future call/permission/login routes cannot accidentally inherit the modal.
internal fun NavDestination?.canShowTrialExpiryNotice(): Boolean =
    this?.let { hasRoute<HomeScreen>() || hasRoute<NewsScreen>() || hasRoute<ClosedScreen>() } == true

@Composable
internal fun TrialExpiryDialog(onDismiss: () -> Unit, onViewSubscriptions: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Deine Testphase ist vorbei") },
        text = {
            Text("Du kannst TOWER weiterhin kostenlos nutzen oder jederzeit ein Abo wählen. " +
                "Anrufe bleiben auch ohne Abo möglich.")
        },
        confirmButton = {
            TextButton(onClick = onViewSubscriptions) { Text("Abos ansehen") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Kostenlos weiternutzen") }
        }
    )
}

@Preview(locale = "de-rDE")
@Composable
private fun TrialExpiryDialogPreview() {
    TowerTheme {
        TrialExpiryDialog(onDismiss = {}, onViewSubscriptions = {})
    }
}
