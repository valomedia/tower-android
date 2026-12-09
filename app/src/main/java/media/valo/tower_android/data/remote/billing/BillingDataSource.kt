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

/**
 * A data source representing the store the subscriptions are sold through.
 */
interface BillingDataSource {

    val state: StateFlow<BillingState>

    /**
     * Restore current store ownership and retry outstanding acknowledgements in this process.
     * Publish failures through [state]; successful restoration clears its own error.
     */
    suspend fun refreshPurchases()

    /**
     * Hand a new subscription purchase to Google Play.
     * Returns after launch, not after checkout; observe [state] for the listener outcome.
     * Without a listener callback, checkout stays reserved until process restart, even after refresh.
     * Existing (including suspended) or pending subscriptions cannot be replaced through this API.
     * Launch failures are published through [state] before throwing [BillingException].
     */
    suspend fun launchPurchase(activity: Activity, tier: SubscriptionTier)

    fun clearError()

    /**
     * Fetch what the store has to say about the subscription tiers.
     *
     * Tiers the store does not know about, or does not want to tell us about, are left out, so
     * the result can be shorter than the list of tiers, down to empty.
     *
     * @return The offers for the tiers the store knows about.
     *
     * @throws BillingException if the store cannot be reached or refuses the request.
     */
    suspend fun getSubscriptionOffers(): List<SubscriptionOffer>

}

/**
 * A store operation failed.
 *
 * @param message   A German user-facing explanation, without store debug data.
 * @param cause     What was thrown underneath, if anything was.
 * @param responseCode Play's machine-readable failure code, when available.
 */
class BillingException(
    message: String,
    cause: Throwable? = null,
    val responseCode: Int? = null
) : Exception(message, cause)
