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

import kotlinx.serialization.Serializable
import kotlin.time.Instant

/**
 * The backend's confirmation of a successful voucher redemption.
 *
 * @property name Display name supplied by the backend, not a subscription tier.
 * @property minutes Granted assistance allowance, not the voucher's validity duration.
 * @property validUntil Server-calculated expiry of the redeemed allowance.
 */
@OptIn(kotlin.time.ExperimentalTime::class)
@Serializable
data class RedeemedVoucher(
    val name: String,
    val minutes: Long,
    val validUntil: Instant
)

/** A fixed redemption receipt for previews and in-memory data sources. */
@OptIn(kotlin.time.ExperimentalTime::class)
val dummyRedeemedVoucher = RedeemedVoucher(
    name = "Willkommensgutschein",
    minutes = 60,
    validUntil = Instant.parse("2030-01-31T12:00:00Z")
)
