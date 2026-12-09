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

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.model.SubscriptionStatus
import media.valo.tower_android.model.TRIAL_DAY_MILLIS
import media.valo.tower_android.model.TRIAL_DURATION_MILLIS
import media.valo.tower_android.model.TrialState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import java.io.IOException
import org.junit.Test

//
//  SettingsRepositoryTest.kt
//  Tower_Android
//

private const val TRIAL_STARTED_AT = 1_700_000_000_000L
private const val ONE_DAY_LATER = TRIAL_STARTED_AT + 24 * 60 * 60 * 1_000L

/**
 * Tests for how the settings repository starts the trial and derives the subscription status and
 * the trial notice from it.
 */
class SettingsRepositoryTest {

    private val clock = FakeTrialClock(TRIAL_STARTED_AT)
    private val dataSource = FakeSettingsDataSource()
    private val repository = SettingsRepository(dataSource, clock)

    @Test
    fun `puts the user on nothing before the trial has started`() = runBlocking {
        assertNull(repository.getTrialStartedAt())
        assertEquals(SubscriptionStatus.NONE, repository.subscriptionStatusFlow.first())
        assertNull(repository.trialStateFlow.first().remainingDays)
        assertFalse(repository.trialStateFlow.first().isExpired)
        assertEquals(0, clock.waits)
    }

    @Test
    fun `starts the trial with the first call`() = runBlocking {
        repository.startTrialIfNeeded(now = TRIAL_STARTED_AT)

        assertEquals(TRIAL_STARTED_AT, repository.getTrialStartedAt())
    }

    @Test
    fun `does not restart the trial with a later call`() = runBlocking {
        repository.startTrialIfNeeded(now = TRIAL_STARTED_AT)
        repository.startTrialIfNeeded(now = ONE_DAY_LATER)

        assertEquals(TRIAL_STARTED_AT, repository.getTrialStartedAt())
    }

    @Test
    fun `puts the user on the trial once it has started`() = runBlocking {
        repository.startTrialIfNeeded(now = TRIAL_STARTED_AT)

        assertEquals(SubscriptionStatus.TRIAL, repository.subscriptionStatusFlow.first())
        assertEquals(10, repository.trialStateFlow.first().remainingDays)
    }

    @Test
    fun `owes no trial notice before the trial has started`() = runBlocking {
        assertFalse(repository.isTrialNoticePending())
    }

    @Test
    fun `owes the trial notice from the start of the trial until it has been seen`() = runBlocking {
        repository.startTrialIfNeeded(now = TRIAL_STARTED_AT)
        assertTrue(repository.isTrialNoticePending())

        repository.markTrialNoticeSeen()
        assertFalse(repository.isTrialNoticePending())
    }

    @Test
    fun `keeps the trial notice seen across later calls`() = runBlocking {
        repository.startTrialIfNeeded(now = TRIAL_STARTED_AT)
        repository.markTrialNoticeSeen()

        repository.startTrialIfNeeded(now = ONE_DAY_LATER)

        assertFalse(repository.isTrialNoticePending())
    }

    @Test
    fun `rounds remaining days up at every exact day boundary`() = runBlocking {
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        for (day in 1..10) {
            clock.advanceTo(TRIAL_STARTED_AT + day * TRIAL_DAY_MILLIS - 1)
            assertEquals(11 - day, repository.trialStateFlow.first().remainingDays)
            clock.advanceTo(TRIAL_STARTED_AT + day * TRIAL_DAY_MILLIS)
            assertEquals(10 - day, repository.trialStateFlow.first().remainingDays)
        }
        assertTrue(repository.trialStateFlow.first().isExpired)
        assertEquals(SubscriptionStatus.EXPIRED, repository.subscriptionStatusFlow.first())
        clock.advanceTo(TRIAL_STARTED_AT + TRIAL_DURATION_MILLIS + 1)
        assertEquals(0, repository.trialStateFlow.first().remainingDays)
    }

    @Test
    fun `emits every day and exact expiry with time alone then stops waiting`() = runBlocking {
        withTimeout(5_000) {
            repository.startTrialIfNeeded(TRIAL_STARTED_AT)
            val states = Channel<TrialState>(Channel.UNLIMITED)
            val collection = launch(start = CoroutineStart.UNDISPATCHED) {
                repository.trialStateFlow.collect { states.send(it) }
            }
            try {
                assertEquals(10, states.receive().remainingDays)
                for (day in 1..10) {
                    clock.advanceTo(TRIAL_STARTED_AT + day * TRIAL_DAY_MILLIS - 1)
                    yield()
                    assertTrue(states.tryReceive().isFailure)
                    clock.advanceTo(TRIAL_STARTED_AT + day * TRIAL_DAY_MILLIS)
                    assertEquals(10 - day, states.receive().remainingDays)
                }
                assertEquals(10, clock.waits)
                clock.advanceTo(TRIAL_STARTED_AT + 100 * TRIAL_DAY_MILLIS)
                yield()
                assertTrue(states.tryReceive().isFailure)
                assertEquals(10, clock.waits)
            } finally {
                collection.cancelAndJoin()
            }
        }
    }

    @Test
    fun `a collector waiting for the first call starts its countdown when connected`() = runBlocking {
        withTimeout(5_000) {
            val states = Channel<TrialState>(Channel.UNLIMITED)
            val collection = launch { repository.trialStateFlow.collect { states.send(it) } }
            try {
                assertNull(states.receive().remainingDays)
                assertEquals(0, clock.waits)
                repository.startTrialIfNeeded(TRIAL_STARTED_AT)
                assertEquals(10, states.receive().remainingDays)
                clock.advanceTo(TRIAL_STARTED_AT + TRIAL_DURATION_MILLIS)
                assertTrue(states.receive().isExpired)
            } finally {
                collection.cancelAndJoin()
            }
        }
    }

    @Test
    fun `untracked upgrades are expired without a timestamp and never start a trial`() = runBlocking {
        val existing = SettingsRepository(FakeSettingsDataSource(isFreshInstall = false), clock)
        assertTrue(existing.trialStateFlow.first().isExpired)
        assertEquals(0, existing.trialStateFlow.first().remainingDays)
        existing.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertNull(existing.getTrialStartedAt())
        assertFalse(existing.isTrialNoticePending())
        assertEquals(0, clock.waits)
    }

    @Test
    fun `suppresses stale unseen start notice at exact expiry`() = runBlocking {
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        clock.advanceTo(TRIAL_STARTED_AT + TRIAL_DURATION_MILLIS - 1)
        assertTrue(repository.isTrialNoticePending())
        clock.advanceTo(TRIAL_STARTED_AT + TRIAL_DURATION_MILLIS)
        assertFalse(repository.isTrialNoticePending())
        repository.startTrialIfNeeded(clock.now())
        assertEquals(TRIAL_STARTED_AT, repository.getTrialStartedAt())
    }

    @Test
    fun `expiry notice is independent of start notice and survives repository recreation`() = runBlocking {
        assertFalse(repository.trialExpiryNoticeSeenFlow.first())
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        repository.markTrialNoticeSeen()
        assertFalse(repository.trialExpiryNoticeSeenFlow.first())
        repository.markTrialExpiryNoticeSeen()
        assertTrue(SettingsRepository(dataSource, clock).trialExpiryNoticeSeenFlow.first())
    }

    @Test
    fun `concurrent repositories cannot replace the first recorded start`() = runBlocking {
        val starts = (0L..30L).map { offset ->
            async { SettingsRepository(dataSource, clock).startTrialIfNeeded(TRIAL_STARTED_AT + offset) }
        }
        starts.awaitAll()
        val recorded = repository.getTrialStartedAt()!!
        assertTrue(recorded in TRIAL_STARTED_AT..TRIAL_STARTED_AT + 30)
        repository.startTrialIfNeeded(ONE_DAY_LATER)
        assertEquals(recorded, repository.getTrialStartedAt())
    }

    @Test
    fun `future recorded timestamp is preserved with days capped at ten`() = runBlocking {
        val future = SettingsRepository(
            FakeSettingsDataSource(trialStartedAt = ONE_DAY_LATER), clock
        )
        assertEquals(10, future.trialStateFlow.first().remainingDays)
        future.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(ONE_DAY_LATER, future.getTrialStartedAt())
    }

    @Test
    fun `does not invent trial state when storage cannot be read`() = runBlocking {
        val broken = object : SettingsDataSource by dataSource {
            override val trialRecordFlow: Flow<TrialRecord> = flow { throw IOException("unreadable") }
        }
        try {
            SettingsRepository(broken, clock).trialStateFlow.first()
            fail("An unreadable trial must not emit a fabricated state")
        } catch (_: IOException) {
            // The caller owns error presentation, not a fabricated trial entitlement.
        }
    }

}
