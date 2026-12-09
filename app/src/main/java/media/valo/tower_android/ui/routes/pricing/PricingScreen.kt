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

package media.valo.tower_android.ui.routes.pricing

//
//  PricingScreen.kt
//  Tower_Android
//

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavController
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import media.valo.tower_android.data.local.preferences.settings.DummySettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.data.remote.billing.DummyBillingDataSource
import media.valo.tower_android.model.FREE_MINUTES_PER_MONTH
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TRIAL_DURATION_DAYS
import media.valo.tower_android.ui.elements.AppBarPreview
import media.valo.tower_android.utils.CoroutineScopeModule

/** Navigation metadata; the current trial state determines whether the notice is still valid. */
@Serializable
data class PricingScreen(val isTrialJustStarted: Boolean = false)

/**
 * Subscription information and optional purchases, independent of the trial phase.
 * [onContinue] leaves pricing after choosing free or returning with an existing subscription.
 */
@Composable
fun PricingScreen(
    isTrialJustStarted: Boolean,
    modifier: Modifier = Modifier,
    viewModel: PricingViewModel = hiltViewModel(
        checkNotNull(LocalViewModelStoreOwner.current) {
            "No ViewModelStoreOwner was provided via LocalViewModelStoreOwner"
        }, null
    ),
    onContinue: () -> Unit = {}
) {
    val scrollState = rememberScrollState()
    val activity = LocalActivity.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var purchaseJob by remember(viewModel) { mutableStateOf<Job?>(null) }
    val billing = viewModel.billingState
    val trial = viewModel.trialState
    val showTrialNotice = isTrialJustStarted && (trial?.remainingDays ?: 0) > 0

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.refreshTrial()
        }
    }
    LaunchedEffect(viewModel, showTrialNotice) {
        if (showTrialNotice) viewModel.markTrialNoticeSeen()
    }
    // Cancel suspended checkout preflight when this host disappears.
    // A checkout already handed to Google Play remains owned by the billing repository.
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) purchaseJob?.cancel()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            purchaseJob?.cancel()
        }
    }

    Column(
        modifier = modifier.verticalScroll(scrollState),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "Unsere Abos",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(8.dp)
        )
        if (showTrialNotice) {
            TrialNotice(modifier = Modifier.padding(8.dp).fillMaxWidth())
        }
        Text(
            text = when {
                viewModel.trialError != null -> viewModel.trialError.orEmpty()
                trial == null -> "Testphase wird geladen…"
                trial.isExpired -> "Deine kostenlose Testphase ist beendet."
                trial.remainingDays == null ->
                    "Deine kostenlose Testphase beginnt mit deinem ersten verbundenen Anruf."
                trial.remainingDays == 1 -> "Deine Testphase läuft noch 1 Tag."
                else -> "Deine Testphase läuft noch ${trial.remainingDays} Tage."
            },
            modifier = Modifier.padding(8.dp)
        )
        Text(
            "Jeden Monat bekommst du $FREE_MINUTES_PER_MONTH Minuten Fernassistenz geschenkt, " +
                "mit oder ohne Abo. Wenn du mehr Minuten brauchst, kannst du jederzeit ein Abo " +
                "wählen – auch vor oder während deiner kostenlosen Testphase.",
            modifier = Modifier.padding(8.dp)
        )
        val ownedTier = billing.ownedTier
        if (!billing.hasActiveSubscription && !billing.hasSuspendedSubscription) {
            OutlinedButton(
                onClick = {
                    viewModel.continueFree()
                    onContinue()
                },
                modifier = Modifier.padding(8.dp).fillMaxWidth()
            ) {
                Text("Kostenlos weiter nutzen")
            }
            if (billing.hasPendingPurchase) {
                Text(
                    "Kostenlos weiternutzen storniert keinen ausstehenden Kauf.",
                    modifier = Modifier.padding(8.dp)
                )
            }
        } else {
            if (billing.hasActiveSubscription) {
                Text(
                    text = if (ownedTier != null) "Dein Abo ${ownedTier.title} ist aktiv." else "Dein Abo ist aktiv.",
                    modifier = Modifier.padding(8.dp)
                )
            }
            if (billing.hasSuspendedSubscription) {
                Text(
                    "Ein Abonnement ist pausiert oder ausgesetzt. Bitte verwalte es bei Google Play.",
                    modifier = Modifier.padding(8.dp)
                )
            }
            Text(
                "Ein Tarifwechsel ist in der App nicht möglich. " +
                    "Die kostenlose Nutzung kündigt kein bestehendes Abo; " +
                    "verwalten oder kündigen kannst du es bei Google Play.",
                modifier = Modifier.padding(8.dp)
            )
            OutlinedButton(
                onClick = {
                    val managedTier = ownedTier.takeUnless { billing.hasSuspendedSubscription }
                    if (!openSubscriptionManagement(context, managedTier)) {
                        viewModel.reportManagementUnavailable()
                    }
                },
                modifier = Modifier.padding(8.dp).fillMaxWidth()
            ) {
                Text("Abo bei Google Play verwalten")
            }
            TextButton(onClick = onContinue) { Text("Zurück") }
        }
        if (billing.hasPendingPurchase) {
            Text(
                "Dein Kauf wartet auf Bestätigung durch Google Play. " +
                    "Bitte schließe keinen weiteren Kauf ab.",
                modifier = Modifier.padding(8.dp)
            )
        }
        when {
            viewModel.isLoading -> Text("Abos werden geladen…", Modifier.padding(8.dp))
            billing.isProcessing || viewModel.isLaunchingPurchase ->
                Text("Dein Kauf wird verarbeitet…", Modifier.padding(8.dp))
            !billing.isReady -> Text(
                "Google Play ist derzeit nicht verfügbar. Du kannst kostenlos weiter nutzen.",
                Modifier.padding(8.dp)
            )
        }
        val errors = listOfNotNull(
            billing.error, viewModel.offersError, viewModel.actionError
        ).distinct()
        for (error in errors) {
            Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
        }
        if (errors.isNotEmpty()) {
            TextButton(onClick = viewModel::clearError) { Text("Fehlermeldung schließen") }
        }
        OutlinedButton(
            onClick = viewModel::refresh,
            enabled = !viewModel.isLoading && !viewModel.isLaunchingPurchase,
            modifier = Modifier.padding(8.dp).fillMaxWidth()
        ) {
            Text("Erneut laden / Käufe wiederherstellen")
        }
        for (tier in SubscriptionTier.entries) {
            SubscriptionTierCard(
                tier = tier,
                offer = viewModel.offerFor(tier),
                isLoading = viewModel.isLoading,
                modifier = Modifier.padding(8.dp).fillMaxWidth(),
                isOwned = ownedTier == tier,
                canPurchase = activity != null && viewModel.canPurchase(tier),
                onPurchase = {
                    if (activity != null && purchaseJob?.isActive != true &&
                        lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                    ) {
                        purchaseJob = scope.launch { viewModel.purchase(activity, tier) }
                    }
                }
            )
        }
        Text(
            "Erfolgsgarantie: wenn wir gemeinsam nicht erfolgreich waren, werden keine Minuten " +
                "verbraucht.",
            modifier = Modifier.padding(8.dp)
        )
    }
}

/** Open a known tier's Play page, or the subscription list when no active tier is known. */
internal fun openSubscriptionManagement(context: Context, tier: SubscriptionTier?): Boolean {
    val uri = Uri.parse("https://play.google.com/store/account/subscriptions").buildUpon()
        .apply {
            if (tier != null) {
                appendQueryParameter("package", "media.valo.tower_android")
                appendQueryParameter("sku", tier.productId)
            }
        }
        .build()
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

/** A note telling the user that their first connected call started the trial. */
@Composable
private fun TrialNotice(modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        modifier = modifier
    ) {
        Text(
            "Deine kostenlose Testphase hat begonnen und läuft $TRIAL_DURATION_DAYS Tage.",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(16.dp)
        )
    }
}

/**
 * Open pricing from the menu without stacking another copy over an existing trial notice.
 * Replacing the argument removes the notice, while back still leads where it led before.
 */
fun NavController.navigateToPricing() {
    navigate(route = PricingScreen()) {
        launchSingleTop = true
    }
}

@Preview(showBackground = true, showSystemUi = true, locale = "de-rDE")
@Composable
@SuppressLint("ViewModelConstructorInComposable")
fun PricingScreenPreview() {
    AppBarPreview { innerPadding ->
        PricingScreen(
            isTrialJustStarted = true,
            modifier = Modifier
                .padding(innerPadding)
                .padding(8.dp)
                .fillMaxSize(),
            viewModel = PricingViewModel(
                billingRepository = BillingRepository(DummyBillingDataSource()),
                settingsRepository = SettingsRepository(DummySettingsDataSource()),
                appScope = CoroutineScopeModule().provideCoroutineScope()
            )
        )
    }
}
