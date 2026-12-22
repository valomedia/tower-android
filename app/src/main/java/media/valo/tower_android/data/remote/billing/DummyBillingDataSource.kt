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

package media.valo.tower_android.data.remote.billing

//
//  DummyBillingDataSource.kt
//  Tower_Android
//

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import media.valo.tower_android.R
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.utils.UiText

/**
 * Preview store with a ready, empty inventory and a fixed-price offer for every tier.
 * Refresh preserves that inventory; checkout publishes a preview-only error in [state].
 */
class DummyBillingDataSource : BillingDataSource {

    private val mutableState = MutableStateFlow(BillingState(isReady = true))
    override val state = mutableState.asStateFlow()

    override suspend fun refreshPurchases() = Unit

    override suspend fun launchPurchase(activity: Activity, tier: SubscriptionTier) {
        mutableState.update { it.copy(error = UiText.string(R.string.billing_error_preview_unavailable)) }
    }

    override fun clearError() {
        mutableState.update { it.copy(error = null) }
    }

    override suspend fun getSubscriptionOffers(): List<SubscriptionOffer> =
        SubscriptionTier.entries.map { tier ->
            SubscriptionOffer(
                tier = tier,
                name = tier.title,
                description = "${tier.minutesPerMonth} Minuten Fernassistenz im Monat.",
                formattedPrice = "9,99 €"
            )
        }

}
