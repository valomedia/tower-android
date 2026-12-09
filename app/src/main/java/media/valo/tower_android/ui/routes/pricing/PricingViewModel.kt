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
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.remote.billing.BillingException
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TrialState
import media.valo.tower_android.utils.AppScope
import java.io.IOException
import javax.inject.Inject

private const val TAG = "PricingViewModel"

/**
 * Store and trial presentation only; neither state is permission to make calls.
 * Refresh once per navigation entry, not on every recomposition or foreground event.
 * Collectors and refreshes stop when this ViewModel is cleared.
 */
@HiltViewModel
class PricingViewModel @Inject constructor(
    private val billingRepository: BillingRepository,
    private val settingsRepository: SettingsRepository,
    @param:AppScope private val appScope: CoroutineScope
) : ViewModel() {

    private val offersByTier = mutableStateMapOf<SubscriptionTier, SubscriptionOffer>()
    private var trialJob: Job? = null

    var billingState by mutableStateOf(billingRepository.state.value)
        private set
    var trialState by mutableStateOf<TrialState?>(null)
        private set
    var trialError by mutableStateOf<String?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isLaunchingPurchase by mutableStateOf(false)
        private set
    var offersError by mutableStateOf<String?>(null)
        private set
    var actionError by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            billingRepository.state.collect { billingState = it }
        }
        observeTrial()
        refresh()
    }

    private fun observeTrial() {
        if (trialJob?.isActive == true) return
        trialJob = viewModelScope.launch {
            settingsRepository.trialStateFlow.catch { error ->
                if (error !is IOException) throw error
                Log.w(TAG, "Could not read the trial state", error)
                trialError = "Die verbleibende Testphase konnte nicht geladen werden."
            }.collect {
                trialState = it
                trialError = null
            }
        }
    }

    fun offerFor(tier: SubscriptionTier): SubscriptionOffer? = offersByTier[tier]

    fun canPurchase(tier: SubscriptionTier): Boolean = canPurchase(tier, billingState)

    private fun canPurchase(tier: SubscriptionTier, state: BillingState): Boolean =
        !isLoading && !isLaunchingPurchase && offerFor(tier) != null &&
            state.isReady && !state.isProcessing && !state.hasPendingPurchase &&
            !state.hasActiveSubscription && !state.hasSuspendedSubscription

    /**
     * Retry prices and restore purchases together.
     * Set the guard before launching so rapid taps cannot queue duplicate requests.
     * Missing offers replace old data rather than leaving stale purchasable tiers behind.
     */
    fun refresh() {
        if (isLoading || isLaunchingPurchase) return
        if (trialError != null) observeTrial()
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
                    offersError = "Preise konnten nicht geladen werden. Bitte versuche es erneut."
                    Log.w(TAG, "Could not load the subscription offers", error)
                }
            } finally {
                isLoading = false
            }
        }
    }

    /**
     * Called from the current screen's cancellable scope, never from viewModelScope or appScope.
     * No Activity is stored in the ViewModel.
     * Recheck authoritative ownership at click time, independently of the rendered button state.
     */
    suspend fun purchase(activity: Activity, tier: SubscriptionTier) {
        if (!canPurchase(tier, billingRepository.state.value)) return
        if (activity.isFinishing || activity.isDestroyed) {
            actionError = "Bitte öffne die Abonnementseite erneut, um den Kauf zu starten."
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

    fun reportManagementUnavailable() {
        actionError = "Google Play konnte nicht geöffnet werden. " +
            "Verwalte dein Abo unter play.google.com/store/account/subscriptions."
    }

    fun clearError() {
        billingRepository.clearError()
        actionError = null
        offersError = null
    }

    /**
     * Explicitly choosing free never changes or cancels a purchase.
     * The acknowledgement outlives navigation away from this screen.
     */
    fun continueFree() {
        // Leaving pricing during the trial must not dismiss its future expiry reminder.
        if (trialState?.isExpired != true) return
        appScope.launch {
            try {
                settingsRepository.markTrialExpiryNoticeSeen()
            } catch (error: IOException) {
                Log.w(TAG, "Could not record the trial expiry notice as seen", error)
            }
        }
    }

    /** Record the first-call notice only while the actual trial is active. */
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
