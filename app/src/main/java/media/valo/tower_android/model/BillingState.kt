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

import media.valo.tower_android.utils.UiText

/**
 * Google Play ownership and operation status for pricing, menu badges, and trial reminders.
 * A failed refresh preserves the last known ownership while clearing [isReady] and reporting [error].
 *
 * @property ownedTier First recognized active tier in declaration order,
 * or `null` for absent or unrecognized active products.
 * @property hasActiveSubscription Whether Play reports a purchased, unsuspended subscription,
 * including products outside the known tiers.
 * @property hasPendingPurchase Whether a purchase is awaiting payment or confirmation in Play.
 * @property hasSuspendedSubscription Whether any subscription is paused or otherwise suspended,
 * including products outside the known tiers.
 * @property isReady Whether ownership has been queried successfully and Play is connected.
 * @property isProcessing Whether an ownership refresh or checkout is in progress.
 * A checkout accepted by Play remains in progress until its purchase callback arrives.
 * @property error User-facing message resolved on presentation, or `null` when clear.
 * Equal messages are the same error, which lets presentation deduplicate and clear them.
 * Checkout errors take precedence over acknowledgement errors, then refresh errors.
 */
data class BillingState(
    val ownedTier: SubscriptionTier? = null,
    val hasActiveSubscription: Boolean = ownedTier != null,
    val hasPendingPurchase: Boolean = false,
    val hasSuspendedSubscription: Boolean = false,
    val isReady: Boolean = false,
    val isProcessing: Boolean = false,
    val error: UiText? = null
)
