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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.days

//
//  TrialStateTest.kt
//  Tower_Android
//

private const val STARTED_AT = 1_700_000_000_000L

class TrialStateTest {
    @Test
    fun `missing start remains unstarted at any instant`() {
        for (now in listOf(Long.MIN_VALUE, 0L, STARTED_AT, Long.MAX_VALUE)) {
            val state = TrialState.at(null, now)
            assertNull(state.remainingDays)
            assertFalse(state.isExpired)
        }
    }

    @Test
    fun `exact start and future starts have ten days remaining`() {
        assertEquals(10, TrialState.at(STARTED_AT, STARTED_AT).remainingDays)
        assertEquals(10, TrialState.at(STARTED_AT, STARTED_AT - 1).remainingDays)
        assertEquals(10, TrialState.at(STARTED_AT, STARTED_AT - 20.days.inWholeMilliseconds).remainingDays)
    }

    @Test
    fun `remaining days round up before at and after every daily boundary`() {
        for (day in 1..10) {
            val boundary = STARTED_AT + day.days.inWholeMilliseconds
            assertEquals(11 - day, TrialState.at(STARTED_AT, boundary - 1).remainingDays)
            assertEquals(10 - day, TrialState.at(STARTED_AT, boundary).remainingDays)
            assertEquals(10 - day, TrialState.at(STARTED_AT, boundary + 1).remainingDays)
        }
    }

    @Test
    fun `trial expires at exactly ten days and stays expired`() {
        val expiry = STARTED_AT + 10.days.inWholeMilliseconds
        assertFalse(TrialState.at(STARTED_AT, expiry - 1).isExpired)
        assertTrue(TrialState.at(STARTED_AT, expiry).isExpired)
        assertEquals(0, TrialState.at(STARTED_AT, expiry + 1).remainingDays)
        assertEquals(0, TrialState.at(STARTED_AT, expiry + 100.days.inWholeMilliseconds).remainingDays)
    }

    @Test
    fun `timestamp extremes cannot overflow into a restarted or shortened trial`() {
        assertEquals(10, TrialState.at(Long.MAX_VALUE, Long.MAX_VALUE).remainingDays)
        assertEquals(10, TrialState.at(Long.MAX_VALUE - 1, Long.MAX_VALUE).remainingDays)
        assertEquals(9, TrialState.at(Long.MIN_VALUE, Long.MIN_VALUE + 1.days.inWholeMilliseconds).remainingDays)
        assertEquals(0, TrialState.at(Long.MIN_VALUE, Long.MAX_VALUE).remainingDays)
        assertEquals(10, TrialState.at(Long.MAX_VALUE, Long.MIN_VALUE).remainingDays)
    }
}
