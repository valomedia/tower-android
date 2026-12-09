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

package media.valo.tower_android.data.local.preferences.settings

//
//  TrialClock.kt
//  Tower_Android
//

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Couples wall time and suspension so tests can advance both without real or virtual timers.
 */
interface TrialClock {
    fun now(): Long

    /** Suspend until the deadline, or earlier if wall time should be rechecked. */
    suspend fun awaitUntil(deadline: Long)
}

internal object SystemTrialClock : TrialClock {
    override fun now(): Long = System.currentTimeMillis()

    override suspend fun awaitUntil(deadline: Long) {
        // Use real time for the real clock, even when a collector uses runTest.
        // Recheck at least once a minute to account for wall-clock corrections.
        withContext(Dispatchers.Default) {
            delay((deadline - now()).coerceIn(1L, 60_000L))
        }
    }
}
