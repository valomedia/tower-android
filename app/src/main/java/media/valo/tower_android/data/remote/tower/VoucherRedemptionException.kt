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

package media.valo.tower_android.data.remote.tower

/**
 * A known redemption rejection without exposing the voucher code or response body.
 * Other exceptions indicate an unconfirmed outcome and must not trigger automatic retries.
 *
 * @property reason The rejection callers can explain to the user.
 */
class VoucherRedemptionException(val reason: Reason) : Exception(reason.name) {
    /** Known local preconditions and backend rejections. */
    enum class Reason {
        /** This installation has no registered user identity; no request was sent. */
        MISSING_USER,
        /** The backend rejected the user ID or voucher code syntax. */
        INVALID_REQUEST,
        /** The code is unknown, expired, or already redeemed. */
        NOT_REDEEMABLE
    }
}
