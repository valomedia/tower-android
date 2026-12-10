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
//  BillingRepository.kt
//  Tower_Android
//

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import javax.inject.Inject

/**
 * App-facing subscription catalogue and purchase operations.
 * Exposes the data source's shared ownership state across pricing, menu, and trial reminders.
 *
 * @param billingDataSource Store coordinator responsible for checkout and ownership.
 */
class BillingRepository @Inject constructor(
    private val billingDataSource: BillingDataSource
) {

    /** Current store ownership, readiness, checkout progress, and user-facing error. */
    val state: StateFlow<BillingState> = billingDataSource.state

    /** Restore ownership and schedule acknowledgement retries; outcomes are published in [state]. */
    suspend fun refreshPurchases() = billingDataSource.refreshPurchases()

    /**
     * Hand a new monthly subscription checkout to the store using the current host.
     * Follow [state] for completion after this call returns.
     * Host lifetime and failure contracts are defined by [BillingDataSource.launchPurchase].
     */
    suspend fun launchPurchase(activity: Activity, tier: SubscriptionTier) =
        billingDataSource.launchPurchase(activity, tier)

    /** Dismiss displayed store errors while preserving ownership and in-flight operations. */
    fun clearError() = billingDataSource.clearError()

    /**
     * Fetch available monthly base-plan offers, indexed by their app tier.
     *
     * @return Offers for the available tiers, possibly an empty map.
     * @throws BillingException if the store cannot be reached or refuses the request.
     */
    suspend fun getSubscriptionOffers(): Map<SubscriptionTier, SubscriptionOffer> =
        billingDataSource.getSubscriptionOffers().associateBy { it.tier }

}
