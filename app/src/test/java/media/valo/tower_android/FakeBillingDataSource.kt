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

package media.valo.tower_android

//
//  FakeBillingDataSource.kt
//  Tower_Android
//

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.data.remote.billing.BillingDataSource
import media.valo.tower_android.data.remote.billing.BillingException
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.utils.UiText

/**
 * A fake implementation of `BillingDataSource`.
 *
 * This answers from memory, so that tests can put the store into a given state.
 *
 * @param offers    The offers to answer with, or `null` to fail the way an unreachable store would.
 */
class FakeBillingDataSource(
    var offers: List<SubscriptionOffer>? = emptyList(),
    initialState: BillingState = BillingState(isReady = true)
) : BillingDataSource {

    private val mutableState = MutableStateFlow(initialState)
    override val state = mutableState.asStateFlow()
    private var checkoutError = initialState.error
    var refreshCount = 0
        private set
    val launchedTiers = mutableListOf<SubscriptionTier>()
    var refreshError: UiText? = null
    var launchError: UiText? = null

    fun setState(state: BillingState) {
        checkoutError = state.error
        mutableState.value = state
    }

    override suspend fun refreshPurchases() {
        refreshCount++
        mutableState.update {
            it.copy(isReady = refreshError == null, error = checkoutError ?: refreshError)
        }
    }

    override suspend fun launchPurchase(activity: Activity, tier: SubscriptionTier) {
        val error = launchError ?: when {
            state.value.isProcessing -> UiText.string(R.string.billing_error_wait)
            state.value.hasPendingPurchase -> UiText.string(R.string.billing_error_pending)
            state.value.hasActiveSubscription || state.value.hasSuspendedSubscription ->
                UiText.string(R.string.billing_error_already_owned)
            !state.value.isReady -> UiText.string(R.string.billing_error_unreachable)
            else -> null
        }
        checkoutError = error
        if (error != null) {
            mutableState.update { it.copy(error = error) }
            throw BillingException(error)
        }
        launchedTiers += tier
        mutableState.update { it.copy(isProcessing = true, error = null) }
    }

    override fun clearError() {
        checkoutError = null
        mutableState.update { it.copy(error = null) }
    }

    override suspend fun getSubscriptionOffers(): List<SubscriptionOffer> =
        offers ?: throw BillingException(UiText.string(R.string.billing_error_unreachable))

}
