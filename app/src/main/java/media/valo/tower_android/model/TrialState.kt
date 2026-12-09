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

//
//  TrialState.kt
//  Tower_Android
//

import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds

/** Full 24-hour days after the first connected call. */
const val TRIAL_DURATION_DAYS = 10

/**
 * Informational local trial state, never a permission to place a call.
 *
 * `remainingDays` is null before the first connected call,
 * 1..10 during the trial (rounded up), and 0 after expiry.
 */
data class TrialState(val remainingDays: Int?) {
    init {
        require(remainingDays == null || remainingDays in 0..TRIAL_DURATION_DAYS)
    }

    val isExpired: Boolean get() = remainingDays == 0

    companion object {
        internal fun at(startedAt: Long?, now: Long): TrialState {
            if (startedAt == null) return TrialState(null)
            if (now <= startedAt) return TrialState(TRIAL_DURATION_DAYS)
            val elapsedMillis = now - startedAt
            // Overflow between ordered timestamps means more than a full trial has elapsed.
            if (elapsedMillis < 0) return TrialState(0)
            val remaining = (TRIAL_DURATION_DAYS.days - elapsedMillis.milliseconds)
                .coerceAtLeast(Duration.ZERO)
            return TrialState(ceil(remaining / 1.days).toInt())
        }
    }
}
