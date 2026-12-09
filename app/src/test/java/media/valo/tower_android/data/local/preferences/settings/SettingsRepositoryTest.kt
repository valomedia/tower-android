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

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.model.TRIAL_DAY_MILLIS
import media.valo.tower_android.model.TRIAL_DURATION_MILLIS
import media.valo.tower_android.model.TrialState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

//
//  SettingsRepositoryTest.kt
//  Tower_Android
//

private const val TRIAL_STARTED_AT = 1_700_000_000_000L
private const val ONE_DAY_LATER = TRIAL_STARTED_AT + TRIAL_DAY_MILLIS

class SettingsRepositoryTest {
    private val dataSource = FakeSettingsDataSource()
    private val repository = SettingsRepository(dataSource)

    @Test
    fun `trial is unstarted until the first connected call`() = runBlocking {
        assertNull(repository.getTrialStartedAt())
        assertNull(repository.getTrialState(TRIAL_STARTED_AT).remainingDays)
        assertFalse(repository.isTrialNoticePending(TRIAL_STARTED_AT))
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(TRIAL_STARTED_AT, repository.getTrialStartedAt())
        assertEquals(10, repository.getTrialState(TRIAL_STARTED_AT).remainingDays)
    }

    @Test
    fun `later calls never replace the recorded start`() = runBlocking {
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        repository.startTrialIfNeeded(ONE_DAY_LATER)
        repository.startTrialIfNeeded(TRIAL_STARTED_AT + TRIAL_DURATION_MILLIS)
        assertEquals(TRIAL_STARTED_AT, repository.getTrialStartedAt())
    }

    @Test
    fun `trial notice is owed while active until seen`() = runBlocking {
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertTrue(repository.isTrialNoticePending(TRIAL_STARTED_AT))
        repository.markTrialNoticeSeen()
        assertFalse(repository.isTrialNoticePending(TRIAL_STARTED_AT))
        repository.startTrialIfNeeded(ONE_DAY_LATER)
        assertFalse(repository.isTrialNoticePending(ONE_DAY_LATER))
    }

    @Test
    fun `snapshots round remaining days up at every boundary`() = runBlocking {
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        for (day in 1..10) {
            val boundary = TRIAL_STARTED_AT + day * TRIAL_DAY_MILLIS
            assertEquals(11 - day, repository.getTrialState(boundary - 1).remainingDays)
            assertEquals(10 - day, repository.getTrialState(boundary).remainingDays)
        }
        assertTrue(repository.getTrialState(TRIAL_STARTED_AT + TRIAL_DURATION_MILLIS).isExpired)
        assertEquals(0, repository.getTrialState(TRIAL_STARTED_AT + TRIAL_DURATION_MILLIS + 1).remainingDays)
    }

    @Test
    fun `timestamp changes emit snapshots without starting a countdown`() = runBlocking {
        withTimeout(5_000) {
            val states = Channel<TrialState>(Channel.UNLIMITED)
            val collection = launch { repository.trialStateFlow.collect { states.send(it) } }
            try {
                assertNull(states.receive().remainingDays)
                repository.startTrialIfNeeded(System.currentTimeMillis())
                assertEquals(10, states.receive().remainingDays)
                val startedAt = repository.getTrialStartedAt()!!
                assertTrue(repository.getTrialState(startedAt + TRIAL_DURATION_MILLIS).isExpired)
                assertTrue(states.tryReceive().isFailure)
                assertEquals(10, repository.getTrialState(startedAt).remainingDays)
            } finally {
                collection.cancelAndJoin()
            }
        }
    }

    @Test
    fun `default snapshot uses current time`() = runBlocking {
        repository.startTrialIfNeeded(System.currentTimeMillis() - 3 * TRIAL_DAY_MILLIS)
        assertEquals(7, repository.getTrialState().remainingDays)
    }

    @Test
    fun `suppresses unseen start notice at exact expiry`() = runBlocking {
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertTrue(repository.isTrialNoticePending(TRIAL_STARTED_AT + TRIAL_DURATION_MILLIS - 1))
        assertFalse(repository.isTrialNoticePending(TRIAL_STARTED_AT + TRIAL_DURATION_MILLIS))
    }

    @Test
    fun `expiry acknowledgement is independent and survives repository recreation`() = runBlocking {
        assertFalse(repository.trialExpiryNoticeSeenFlow.first())
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        repository.markTrialNoticeSeen()
        assertFalse(repository.trialExpiryNoticeSeenFlow.first())
        repository.markTrialExpiryNoticeSeen()
        assertTrue(SettingsRepository(dataSource).trialExpiryNoticeSeenFlow.first())
    }

    @Test
    fun `concurrent repositories cannot replace the first start`() = runBlocking {
        (0L..30L).map { offset ->
            async { SettingsRepository(dataSource).startTrialIfNeeded(TRIAL_STARTED_AT + offset) }
        }.awaitAll()
        val recorded = repository.getTrialStartedAt()!!
        assertTrue(recorded in TRIAL_STARTED_AT..TRIAL_STARTED_AT + 30)
        repository.startTrialIfNeeded(ONE_DAY_LATER)
        assertEquals(recorded, repository.getTrialStartedAt())
    }

    @Test
    fun `future timestamp is preserved with remaining days capped at ten`() = runBlocking {
        val future = SettingsRepository(FakeSettingsDataSource(trialStartedAt = ONE_DAY_LATER))
        assertEquals(10, future.getTrialState(TRIAL_STARTED_AT).remainingDays)
        future.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(ONE_DAY_LATER, future.getTrialStartedAt())
    }

    @Test
    fun `unreadable storage propagates from snapshots and flows`() = runBlocking {
        val broken = object : SettingsDataSource by dataSource {
            override val trialStartedAtFlow: Flow<Long?> = flow { throw IOException("unreadable") }
        }
        val repository = SettingsRepository(broken)
        for (read in listOf<suspend () -> TrialState>(
            { repository.getTrialState(TRIAL_STARTED_AT) },
            { repository.trialStateFlow.first() }
        )) {
            try {
                read()
                fail("Unreadable storage must not fabricate trial state")
            } catch (_: IOException) {
                // The caller handles storage failure.
            }
        }
    }
}
