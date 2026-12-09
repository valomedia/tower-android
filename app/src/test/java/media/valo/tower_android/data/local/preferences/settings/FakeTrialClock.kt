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
//  FakeTrialClock.kt
//  Tower_Android
//

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/** A manually advanced clock with no delay, polling, or runTest scheduler tasks. */
class FakeTrialClock(initialTime: Long) : TrialClock {
    private val time = MutableStateFlow(initialTime)

    var waits = 0
        private set

    override fun now(): Long = time.value

    fun advanceTo(now: Long) {
        require(now >= time.value)
        time.value = now
    }

    override suspend fun awaitUntil(deadline: Long) {
        waits++
        time.first { it >= deadline }
    }
}
