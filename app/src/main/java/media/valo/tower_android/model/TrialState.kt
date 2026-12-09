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

internal const val TRIAL_DAY_MILLIS = 24 * 60 * 60 * 1_000L
internal const val TRIAL_DURATION_MILLIS = TRIAL_DURATION_DAYS * TRIAL_DAY_MILLIS

/**
 * Informational local trial state, never a permission to place a call.
 *
 * `remainingDays` is null while a fresh install awaits its first connected call,
 * 1..10 during the trial (rounded up), and 0 after expiry or an untracked upgrade.
 */
data class TrialState(val remainingDays: Int?) {
    init {
        require(remainingDays == null || remainingDays in 0..TRIAL_DURATION_DAYS)
    }

    val isExpired: Boolean get() = remainingDays == 0

    companion object {
        internal fun at(startedAt: Long?, expiredWithoutStart: Boolean, now: Long): TrialState {
            if (startedAt == null) return TrialState(if (expiredWithoutStart) 0 else null)
            // Saturate at the largest representable timestamp rather than overflow.
            val expiresAt = expiryAt(startedAt)
            if (now >= expiresAt) return TrialState(0)
            if (now <= startedAt) return TrialState(TRIAL_DURATION_DAYS)
            val remainingMillis = expiresAt - now
            return TrialState(((remainingMillis - 1) / TRIAL_DAY_MILLIS + 1).toInt())
        }

        internal fun expiryAt(startedAt: Long): Long =
            startedAt.coerceAtMost(Long.MAX_VALUE - TRIAL_DURATION_MILLIS) + TRIAL_DURATION_MILLIS
    }
}
