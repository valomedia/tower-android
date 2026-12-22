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
//  BillingDataSource.kt
//  Tower_Android
//

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.utils.UiText

/**
 * Store catalogue, ownership restoration, and checkout for subscription tiers.
 * UI callers observe [state] for ownership changes and operation outcomes.
 */
interface BillingDataSource {

    /** Latest ownership snapshot, store readiness, checkout progress, and user-facing error. */
    val state: StateFlow<BillingState>

    /**
     * Restore current store ownership and schedule outstanding purchase acknowledgements.
     * Failures are published through [state], retaining the last known ownership.
     * Successful restoration clears the refresh error;
     * checkout and acknowledgement errors retain their own lifetimes.
     */
    suspend fun refreshPurchases()

    /**
     * Launch checkout for a new subscription's monthly base plan.
     * Requires a ready store and an empty subscription inventory,
     * including pending and suspended purchases.
     *
     * Returns after Play handles the launch request;
     * observe [state] for the asynchronous checkout result.
     * Once accepted, checkout stays reserved until the purchase callback or process restart.
     * The caller owns preflight cancellation when the host stops or leaves composition.
     *
     * @param activity Current checkout host, alive through the handoff to Play.
     * @param tier Tier whose current product and monthly plan are queried before launch.
     * @throws BillingException if preflight or launch fails, after publishing the error to [state].
     */
    suspend fun launchPurchase(activity: Activity, tier: SubscriptionTier)

    /** Dismiss displayed errors while preserving ownership and outstanding operations. */
    fun clearError()

    /**
     * Fetch store names, descriptions, and formatted monthly base-plan prices.
     * Only recognized tiers with an available monthly base plan are included.
     *
     * @return Available offers, possibly an empty list.
     * @throws BillingException if the store cannot be reached or refuses the request.
     */
    suspend fun getSubscriptionOffers(): List<SubscriptionOffer>

}

/**
 * A store failure with a message suitable for display in pricing.
 *
 * The exception's own [message] is not for display:
 * it is a debug representation of the resource ID and arguments in [userMessage].
 *
 * @param userMessage   Explanation containing only app-controlled text, resolved when presented.
 * @param cause         Underlying failure, when available.
 * @property responseCode   Play's machine-readable failure code, when available.
 */
class BillingException(
    val userMessage: UiText,
    cause: Throwable? = null,
    val responseCode: Int? = null
) : Exception(userMessage.toString(), cause)
