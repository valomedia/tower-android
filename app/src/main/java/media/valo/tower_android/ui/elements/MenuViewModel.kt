/******************************************************************************
 * Copyright (c) 2024-2026 valo.media GmbH                                    *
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

//
//  MenuViewModel.kt
//  Tower_Android
//

import android.util.Log
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import media.valo.tower_android.R
import media.valo.tower_android.data.local.preferences.PreferencesManager
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.model.TrialState
import media.valo.tower_android.utils.UiText
import java.io.IOException
import javax.inject.Inject

/**
 * Profile details and subscription badge for the navigation drawer.
 *
 * @param preferencesManager Persisted user identity and local trial snapshots.
 * @param billingRepository Shared store ownership, refreshed by the application root.
 */
@HiltViewModel
class MenuViewModel @Inject constructor(
    preferencesManager: PreferencesManager,
    billingRepository: BillingRepository
) : ViewModel() {

    /**
     * A `Flow` that emits the username every time it is updated.
     *
     * This will emit the new username each time the username is set. When the username is unset, it
     * will emit `null`.
     */
    val userIdFlow: Flow<String?> = preferencesManager.credentialRepository.userIdFlow

    /**
     * A `Flow` that emits the first name every time it is updated.
     *
     * This will emit the new name each time it is set. When the name is unset, it will emit `null`.
     */
    val firstNameFlow: Flow<String?> = preferencesManager.profileRepository.firstNameFlow

    /**
     * A `Flow` that emits the last name every time it is updated.
     *
     * This will emit the new name each time it is set. When the name is unset, it will emit `null`.
     */
    val lastNameFlow: Flow<String?> = preferencesManager.profileRepository.lastNameFlow

    /**
     * Subscription badge text, resolved on presentation, ordered by active tier, other active ownership,
     * suspended subscription, pending purchase, then local trial status.
     * Expired trials show free usage; an unstarted trial yields `null` to omit the badge.
     *
     * Recollect on drawer opening or foreground to update the remaining trial days.
     * A trial-read failure falls back to store ownership for the badge.
     */
    val subscriptionBadgeFlow: Flow<UiText?> = combine(
        preferencesManager.settingsRepository.trialStateFlow.catch { error ->
            if (error !is IOException) throw error
            Log.w("MenuViewModel", "Could not read the trial state", error)
            emit(TrialState(remainingDays = null))
        },
        billingRepository.state
    ) { trial, billing ->
        when {
            billing.ownedTier != null -> UiText.string(R.string.badge_tier, billing.ownedTier.title)
            billing.hasActiveSubscription -> UiText.string(R.string.badge_subscription_active)
            billing.hasSuspendedSubscription -> UiText.string(R.string.badge_subscription_suspended)
            billing.hasPendingPurchase -> UiText.string(R.string.badge_purchase_pending)
            trial.isExpired -> UiText.string(R.string.badge_free)
            trial.remainingDays == null -> null
            else -> UiText.plural(R.plurals.badge_trial_days, trial.remainingDays, trial.remainingDays)
        }
    }.distinctUntilChanged()

}
