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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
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
import media.valo.tower_android.R
import media.valo.tower_android.data.local.preferences.settings.DummySettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.data.remote.billing.DummyBillingDataSource
import media.valo.tower_android.data.remote.tower.DummyTowerDataSource
import media.valo.tower_android.data.remote.tower.TowerRepository
import media.valo.tower_android.model.FREE_MINUTES_PER_MONTH
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TRIAL_DURATION_DAYS
import media.valo.tower_android.ui.elements.AppBarPreview
import media.valo.tower_android.ui.routes.vouchers.VoucherContent
import media.valo.tower_android.ui.routes.vouchers.VoucherViewModel
import media.valo.tower_android.utils.CoroutineScopeModule
import media.valo.tower_android.utils.asString

/**
 * Navigation destination for subscription pricing and checkout.
 *
 * @property isTrialJustStarted Request the first-call trial notice.
 * The screen displays it while the persisted trial snapshot is still active.
 */
@Serializable
data class PricingScreen(val isTrialJustStarted: Boolean = false)

/**
 * Present trial status, subscription offers, checkout, Play management, and voucher redemption.
 * Voucher redemption remains available independently of Play billing at the bottom of the screen.
 * New subscriptions can be purchased before, during, or after the local trial.
 * Free continuation is a local navigation action, available offline.
 * Known active and suspended subscriptions expose Play management instead.
 * Pull-to-refresh reloads trial status, ownership, and offers;
 * accessibility services expose the same operation as a named action.
 *
 * @param isTrialJustStarted Request and acknowledge the first-call notice while the trial is active.
 * @param snackbarHostState App-level host for dismissible purchase, price, and trial-read failures.
 * @param modifier Layout modifier for the pricing content.
 * @param viewModel Store and trial presentation state, retained across configuration changes.
 * @param voucherViewModel Redemption state retained for this pricing destination, independent of refresh.
 * @param onContinue Leave pricing after the user chooses to keep using the app for free.
 * The host supplies navigation; the default callback leaves the screen in place.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PricingScreen(
    isTrialJustStarted: Boolean,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    viewModel: PricingViewModel = hiltViewModel(
        checkNotNull(LocalViewModelStoreOwner.current) {
            "No ViewModelStoreOwner was provided via LocalViewModelStoreOwner"
        }, null
    ),
    voucherViewModel: VoucherViewModel = hiltViewModel(),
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
    val errors = viewModel.errors
    // Resolved in composition, because the effect below is not composable.
    val errorMessage = errors.map { it.asString() }.joinToString("\n")
    val refreshActionLabel = stringResource(R.string.pricing_refresh_action)

    LaunchedEffect(viewModel, lifecycleOwner, snackbarHostState, errors, errorMessage) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (errors.isNotEmpty()) {
                snackbarHostState.showSnackbar(
                    message = errorMessage,
                    withDismissAction = true,
                    duration = SnackbarDuration.Long
                )
                viewModel.clearError(errors)
            }
        }
    }

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.refreshTrial()
        }
    }
    // Re-evaluate presentation after trial loading or an in-place route-argument replacement.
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

    PullToRefreshBox(
        isRefreshing = viewModel.isLoading,
        onRefresh = viewModel::refresh,
        modifier = modifier.imePadding().semantics {
            if (!viewModel.isLoading && !viewModel.isLaunchingPurchase) {
                customActions = listOf(
                    CustomAccessibilityAction(refreshActionLabel) {
                        viewModel.refresh()
                        true
                    }
                )
            }
        }
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                stringResource(R.string.pricing_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(8.dp)
            )
            if (showTrialNotice) {
                TrialNotice(modifier = Modifier.padding(8.dp).fillMaxWidth())
            }
            if (trial != null) {
                Text(
                    text = when {
                        trial.isExpired -> stringResource(R.string.pricing_trial_ended)
                        trial.remainingDays == null ->
                            stringResource(R.string.pricing_trial_not_started)
                        else -> pluralStringResource(
                            R.plurals.pricing_trial_days_remaining,
                            trial.remainingDays,
                            trial.remainingDays
                        )
                    },
                    modifier = Modifier.padding(8.dp)
                )
            }
            Text(
                pluralStringResource(
                    R.plurals.pricing_free_minutes,
                    FREE_MINUTES_PER_MONTH,
                    FREE_MINUTES_PER_MONTH
                ),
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
                    Text(stringResource(R.string.pricing_continue_free))
                }
                if (billing.hasPendingPurchase) {
                    Text(
                        stringResource(R.string.pricing_continue_free_pending),
                        modifier = Modifier.padding(8.dp)
                    )
                }
            } else {
                if (billing.hasActiveSubscription) {
                    Text(
                        text = if (ownedTier != null) {
                            stringResource(R.string.pricing_active_tier, ownedTier.title)
                        } else {
                            stringResource(R.string.pricing_active)
                        },
                        modifier = Modifier.padding(8.dp)
                    )
                }
                if (billing.hasSuspendedSubscription) {
                    Text(
                        stringResource(R.string.pricing_suspended),
                        modifier = Modifier.padding(8.dp)
                    )
                }
                Text(
                    stringResource(R.string.pricing_no_plan_change),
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
                    Text(stringResource(R.string.pricing_manage))
                }
            }
            if (billing.hasPendingPurchase) {
                Text(
                    stringResource(R.string.pricing_pending_notice),
                    modifier = Modifier.padding(8.dp)
                )
            }
            when {
                viewModel.isLoading ->
                    Text(stringResource(R.string.pricing_loading), Modifier.padding(8.dp))
                billing.isProcessing || viewModel.isLaunchingPurchase ->
                    Text(stringResource(R.string.pricing_processing), Modifier.padding(8.dp))
                !billing.isReady -> Text(
                    stringResource(R.string.pricing_play_unavailable),
                    Modifier.padding(8.dp)
                )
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
                stringResource(R.string.pricing_guarantee),
                modifier = Modifier.padding(8.dp)
            )
            VoucherContent(
                state = voucherViewModel.state,
                onCodeChange = voucherViewModel::updateCode,
                onRedeem = voucherViewModel::redeem,
                onRedeemAnother = voucherViewModel::redeemAnother,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Open Play subscription management through an external activity.
 *
 * @param context Activity-capable context used to launch the link.
 * @param tier Active tier for a product-specific page, or `null` for the full subscription list.
 * @return Whether an activity accepted the link.
 * Missing handlers and security restrictions return `false` for an in-app fallback message.
 */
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

/** Announce the trial duration after the first connected call recorded by trial tracking. */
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
            pluralStringResource(
                R.plurals.pricing_trial_started,
                TRIAL_DURATION_DAYS,
                TRIAL_DURATION_DAYS
            ),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(16.dp)
        )
    }
}

/**
 * Open ordinary pricing from the menu or expiry reminder.
 * If pricing is already on top, replace its route argument with [PricingScreen]'s default
 * to clear the first-call notice and preserve the existing Back destination.
 */
fun NavController.navigateToPricing() {
    navigate(route = PricingScreen()) {
        launchSingleTop = true
    }
}

/** Preview pricing with a fresh-install trial state and fixed store offers. */
@Preview(showBackground = true, showSystemUi = true, locale = "de-rDE")
@Composable
@SuppressLint("ViewModelConstructorInComposable")
fun PricingScreenPreview() {
    AppBarPreview { innerPadding ->
        PricingScreen(
            isTrialJustStarted = true,
            snackbarHostState = remember { SnackbarHostState() },
            modifier = Modifier
                .padding(innerPadding)
                .padding(8.dp)
                .fillMaxSize(),
            viewModel = PricingViewModel(
                billingRepository = BillingRepository(DummyBillingDataSource()),
                settingsRepository = SettingsRepository(DummySettingsDataSource()),
                appScope = CoroutineScopeModule().provideCoroutineScope()
            ),
            voucherViewModel = VoucherViewModel(TowerRepository(DummyTowerDataSource()))
        )
    }
}
