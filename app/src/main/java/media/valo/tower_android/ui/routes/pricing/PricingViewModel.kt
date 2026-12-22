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
//  PricingViewModel.kt
//  Tower_Android
//

import android.app.Activity
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import media.valo.tower_android.R
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.remote.billing.BillingException
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TrialState
import media.valo.tower_android.utils.AppScope
import media.valo.tower_android.utils.UiText
import java.io.IOException
import javax.inject.Inject

private const val TAG = "PricingViewModel"

/** The manual address of Play's subscription management, shown when the link cannot be opened. */
private const val MANAGEMENT_URL_TEXT = "play.google.com/store/account/subscriptions"

/**
 * Pricing presentation combining store offers, purchase status, and local trial snapshots.
 * Creation restores ownership and loads offers once; [refresh] explicitly retries both.
 * Offers survive recomposition and configuration changes with this ViewModel.
 * The screen calls [refreshTrial] on entry and foreground to update elapsed days.
 *
 * Store and trial collection run in [viewModelScope].
 * Checkout preflight belongs to the screen's cancellable scope,
 * while notice acknowledgements run in [appScope] across navigation.
 *
 * @param billingRepository Shared store state and purchase operations.
 * @param settingsRepository Persisted trial start and notice acknowledgements.
 * @param appScope Application-lifetime scope for notice writes.
 */
@HiltViewModel
class PricingViewModel @Inject constructor(
    private val billingRepository: BillingRepository,
    private val settingsRepository: SettingsRepository,
    @param:AppScope private val appScope: CoroutineScope
) : ViewModel() {

    private val offersByTier = mutableStateMapOf<SubscriptionTier, SubscriptionOffer>()
    private var trialJob: Job? = null

    /** Latest shared ownership, readiness, checkout progress, and store error. */
    var billingState by mutableStateOf(billingRepository.state.value)
        private set
    /** Current local trial snapshot, or `null` while the start time is unavailable. */
    var trialState by mutableStateOf<TrialState?>(null)
        private set
    /** Trial-read failure for snackbar presentation, cleared by dismissal or a successful read. */
    var trialError by mutableStateOf<UiText?>(null)
        private set
    /** Whether ownership restoration and offer loading are in progress. */
    var isLoading by mutableStateOf(false)
        private set
    /** Whether checkout preflight or the launch call is running; later progress is in [billingState]. */
    var isLaunchingPurchase by mutableStateOf(false)
        private set
    /** Offer-loading failure, cleared by a new refresh or [clearError]. */
    var offersError by mutableStateOf<UiText?>(null)
        private set
    /** Checkout-host or subscription-management failure that the screen can dismiss. */
    var actionError by mutableStateOf<UiText?>(null)
        private set

    /**
     * Current failures, combined for a single snackbar and deduplicated by message.
     * They are resolved when presented, so they follow the language in effect then.
     */
    val errors: List<UiText>
        get() = listOfNotNull(billingState.error, offersError, actionError, trialError).distinct()

    init {
        viewModelScope.launch {
            billingRepository.state.collect { billingState = it }
        }
        refresh()
    }

    /**
     * Restart trial collection to recalculate elapsed days and observe future start-time changes.
     * A read failure clears the snapshot and publishes [trialError].
     */
    fun refreshTrial() {
        trialJob?.cancel()
        trialJob = viewModelScope.launch {
            settingsRepository.trialStateFlow.catch { error ->
                if (error !is IOException) throw error
                Log.w(TAG, "Could not read the trial state", error)
                trialState = null
                trialError = UiText.string(R.string.pricing_error_trial_unavailable)
            }.collect {
                trialState = it
                trialError = null
            }
        }
    }

    /**
     * Return the cached store offer for [tier].
     * `null` means offers have yet to load, loading failed, or the store omitted this tier.
     * A refresh retains the previous offers until its result replaces them.
     */
    fun offerFor(tier: SubscriptionTier): SubscriptionOffer? = offersByTier[tier]

    /**
     * Whether the displayed offer and billing snapshot permit starting a new subscription.
     * The screen also checks host availability; [purchase] rechecks current repository state.
     * Eligibility applies equally before, during, and after the local trial.
     */
    fun canPurchase(tier: SubscriptionTier): Boolean = canPurchase(tier, billingState)

    private fun canPurchase(tier: SubscriptionTier, state: BillingState): Boolean =
        !isLoading && !isLaunchingPurchase && offerFor(tier) != null &&
            state.isReady && !state.isProcessing && !state.hasPendingPurchase &&
            !state.hasActiveSubscription && !state.hasSuspendedSubscription

    /**
     * Refresh the trial snapshot, restore ownership, then reload available offers.
     * Calls during an existing load or checkout launch refresh only the trial collection.
     * A successful catalogue response replaces all cached offers;
     * a catalogue failure clears them and publishes [offersError].
     * Ownership errors are exposed through [billingState].
     */
    fun refresh() {
        refreshTrial()
        if (isLoading || isLaunchingPurchase) return
        isLoading = true
        offersError = null
        actionError = null
        viewModelScope.launch {
            try {
                try {
                    billingRepository.refreshPurchases()
                } catch (_: BillingException) {
                    // BillingState owns restoration errors and clears them on recovery.
                }
                try {
                    val offers = billingRepository.getSubscriptionOffers()
                    offersByTier.clear()
                    offersByTier.putAll(offers)
                } catch (error: BillingException) {
                    offersByTier.clear()
                    offersError = UiText.string(R.string.pricing_error_offers)
                    Log.w(TAG, "Could not load the subscription offers", error)
                }
            } finally {
                isLoading = false
            }
        }
    }

    /**
     * Launch checkout after rechecking current repository state and the activity's lifetime.
     * An ineligible tier leaves the current state unchanged.
     * Call from the screen's scope and cancel preflight when its host stops or leaves composition.
     * The billing coordinator owns checkout after Play accepts the handoff.
     *
     * @param activity Current host, used for this invocation.
     * @param tier Subscription whose monthly base plan should be purchased.
     */
    suspend fun purchase(activity: Activity, tier: SubscriptionTier) {
        if (!canPurchase(tier, billingRepository.state.value)) return
        if (activity.isFinishing || activity.isDestroyed) {
            actionError = UiText.string(R.string.error_reopen_subscription_page)
            return
        }
        isLaunchingPurchase = true
        actionError = null
        try {
            billingRepository.launchPurchase(activity, tier)
        } catch (_: BillingException) {
            // BillingState owns purchase errors, including later callback recovery.
        } finally {
            isLaunchingPurchase = false
        }
    }

    /** Show a manual Play management URL after opening the external subscription page fails. */
    fun reportManagementUnavailable() {
        actionError = UiText.string(
            R.string.pricing_error_management_unavailable,
            MANAGEMENT_URL_TEXT
        )
    }

    /**
     * Dismiss errors whose current message matches one of the displayed [messages].
     * A matching store message resets the repository's purchase, restoration, and acknowledgement errors.
     * Local action, offer, and trial errors are matched individually.
     * Ownership and purchase eligibility retain their current values.
     */
    fun clearError(messages: List<UiText> = errors) {
        if (billingRepository.state.value.error in messages) billingRepository.clearError()
        if (actionError in messages) actionError = null
        if (offersError in messages) offersError = null
        if (trialError in messages) trialError = null
    }

    /**
     * Acknowledge the expiry reminder when free continuation is chosen after trial expiry.
     * The write outlives navigation away from pricing; failures are logged for a later retry.
     * Existing and pending purchases retain their Play status.
     */
    fun continueFree() {
        if (trialState?.isExpired != true) return
        appScope.launch {
            try {
                settingsRepository.markTrialExpiryNoticeSeen()
            } catch (error: IOException) {
                Log.w(TAG, "Could not record the trial expiry notice as seen", error)
            }
        }
    }

    /**
     * Record presentation of the first-call notice while the trial is active.
     * The write runs in application scope across navigation away from pricing.
     * A write failure is logged and leaves the notice eligible for a later startup.
     */
    fun markTrialNoticeSeen() {
        if ((trialState?.remainingDays ?: 0) <= 0) return
        appScope.launch {
            try {
                settingsRepository.markTrialNoticeSeen()
            } catch (error: IOException) {
                Log.w(TAG, "Could not record the trial notice as seen", error)
            }
        }
    }
}
