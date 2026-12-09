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

/** Offers pricing once after expiry, without restricting calls or startup. */
@HiltViewModel
class TrialExpiryViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val billingRepository: BillingRepository,
    @param:AppScope private val appScope: CoroutineScope
) : ViewModel() {
    private val shown = MutableStateFlow(false)
    private var refreshJob: Job? = null

    // Collected only while the app is visible, so foregrounding also recomputes wall-clock expiry.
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

    /** Do not make navigation or calls wait for a store round trip. */
    fun onForeground() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            try {
                billingRepository.refreshPurchases()
            } catch (_: BillingException) {
                // Billing exposes its error on the pricing page, not as an app-wide modal.
            }
        }
    }

    /** Persist presentation so Back, free continuation, and drawer navigation all dismiss it. */
    fun markNoticeShown() {
        shown.value = true
        appScope.launch {
            try {
                settingsRepository.markTrialExpiryNoticeSeen()
            } catch (error: IOException) {
                // Remember presentation this session even if persistence is unavailable.
                Log.w(TAG, "Could not record the trial expiry notice as seen", error)
            }
        }
    }
}

private const val TAG = "TrialExpiryViewModel"
