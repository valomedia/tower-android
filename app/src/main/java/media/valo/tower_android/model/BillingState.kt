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

package media.valo.tower_android.model

/**
 * Store ownership only, not a server entitlement or permission to make calls.
 * Readiness requires a successful ownership query, not merely a catalogue response.
 * A failed refresh preserves the last known ownership and reports an error.
 */
data class BillingState(
    /** The recognized active tier, if any; null does not imply absence of ownership. */
    val ownedTier: SubscriptionTier? = null,
    /** Includes unrecognized active products, but excludes pending and suspended purchases. */
    val hasActiveSubscription: Boolean = ownedTier != null,
    val hasPendingPurchase: Boolean = false,
    /** Includes paused or otherwise suspended subscriptions, even for unrecognized products. */
    val hasSuspendedSubscription: Boolean = false,
    val isReady: Boolean = false,
    val isProcessing: Boolean = false,
    val error: String? = null
)
