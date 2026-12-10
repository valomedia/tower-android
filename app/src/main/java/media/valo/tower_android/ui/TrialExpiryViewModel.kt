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

package media.valo.tower_android.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.remote.billing.BillingException
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.utils.AppScope
import java.io.IOException
import javax.inject.Inject

/**
 * Coordinate the one-time pricing reminder after the local trial expires.
 * Eligibility combines trial persistence with current Play ownership and operation status.
 * [TrialExpiryNavigation] selects a suitable destination and records presentation.
 *
 * @param settingsRepository Trial snapshots and the persisted expiry acknowledgement.
 * @param billingRepository Shared store ownership, refreshed when the app resumes.
 * @param appScope Application-lifetime scope for persisting reminder presentation.
 */
@HiltViewModel
class TrialExpiryViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val billingRepository: BillingRepository,
    @param:AppScope private val appScope: CoroutineScope
) : ViewModel() {
    private val shown = MutableStateFlow(false)
    private var refreshJob: Job? = null

    /**
     * Whether an expired trial is due its pricing reminder.
     * Eligibility requires ready, idle, error-free billing
     * with active, pending, and suspended subscription flags all clear.
     * Both persisted acknowledgement and presentation in this ViewModel suppress the reminder.
     *
     * Collect while resumed and recollect on foreground to recalculate wall-clock expiry.
     * A settings read failure emits `false` until the next collection attempt.
     */
    val showNotice = combine(
        settingsRepository.trialStateFlow,
        settingsRepository.trialExpiryNoticeSeenFlow,
        billingRepository.state,
        shown
    ) { trial, seen, billing, shownLocally ->
        trial.isExpired && !seen && !shownLocally && billing.isReady &&
            !billing.isProcessing && billing.error == null &&
            !billing.hasActiveSubscription && !billing.hasPendingPurchase && !billing.hasSuspendedSubscription
    }.catch { error ->
        if (error !is IOException) throw error
        Log.w(TAG, "Could not read the trial reminder preference", error)
        emit(false)
    }

    /**
     * Start an asynchronous ownership refresh when the app resumes.
     * Repeated calls share an active refresh; failures remain in the shared billing state.
     */
    fun onForeground() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            try {
                billingRepository.refreshPurchases()
            } catch (_: BillingException) {
                // Pricing renders the shared billing error.
            }
        }
    }

    /**
     * Acknowledge presentation immediately in this ViewModel and persist it in application scope.
     * Call after navigating to pricing, so any subsequent exit leaves the reminder dismissed.
     * A write failure preserves local suppression for this ViewModel's lifetime;
     * a later app session may offer the reminder again.
     */
    fun markNoticeShown() {
        shown.value = true
        appScope.launch {
            try {
                settingsRepository.markTrialExpiryNoticeSeen()
            } catch (error: IOException) {
                Log.w(TAG, "Could not record the trial expiry notice as seen", error)
            }
        }
    }
}

private const val TAG = "TrialExpiryViewModel"
