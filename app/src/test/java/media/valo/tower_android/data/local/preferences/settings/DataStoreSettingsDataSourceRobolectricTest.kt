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

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import media.valo.tower_android.createTemporaryPreferencesDataStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

//
//  DataStoreSettingsDataSourceRobolectricTest.kt
//  Tower_Android
//

private const val DEFAULT_API_ENDPOINT = "https://api.tower-assist.de"
private const val CUSTOM_API_ENDPOINT = "https://api.dev.tower-assist.de"
private const val NEWS_VERSION = "1.2.0"
private const val TRIAL_STARTED_AT = 1_700_000_000_000L

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DataStoreSettingsDataSourceRobolectricTest {

    private val dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() {
        dataStoreScope.cancel()
    }

    private fun store(name: String): DataStore<Preferences> = createTemporaryPreferencesDataStore(
        context = ApplicationProvider.getApplicationContext(),
        scope = dataStoreScope,
        name = name
    )

    @Test
    fun `persists api endpoint through android data store`() = runBlocking {
        val source = DataStoreSettingsDataSource(store("settings_api"))
        assertNull(source.apiEndpointFlow.first())
        source.setApiEndpoint(CUSTOM_API_ENDPOINT)
        assertEquals(CUSTOM_API_ENDPOINT, source.apiEndpointFlow.first())
        source.setApiEndpoint(null)
        assertNull(source.apiEndpointFlow.first())
    }

    @Test
    fun `persists last seen news version through android data store`() = runBlocking {
        val source = DataStoreSettingsDataSource(store("settings_news"))
        assertNull(source.lastSeenNewsVersionFlow.first())
        source.setLastSeenNewsVersion(NEWS_VERSION)
        assertEquals(NEWS_VERSION, source.lastSeenNewsVersionFlow.first())
        source.setLastSeenNewsVersion(null)
        assertNull(source.lastSeenNewsVersionFlow.first())
    }

    @Test
    fun `missing timestamp permits a first start without any prior reader`() = runBlocking {
        val source = DataStoreSettingsDataSource(store("settings_trial"))
        source.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(TRIAL_STARTED_AT, source.trialStartedAtFlow.first())
        source.startTrialIfNeeded(TRIAL_STARTED_AT + 1)
        assertEquals(TRIAL_STARTED_AT, source.trialStartedAtFlow.first())
    }

    @Test
    fun `reading an unstarted trial does not write preferences`() = runBlocking {
        val dataStore = store("unstarted_trial")
        val readOnly = object : DataStore<Preferences> by dataStore {
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                error("Reading trial state must not write preferences")
            }
        }
        val repository = SettingsRepository(DataStoreSettingsDataSource(readOnly))
        assertNull(repository.getTrialStartedAt())
        assertNull(repository.trialStateFlow.first().remainingDays)
        assertTrue(dataStore.data.first().asMap().isEmpty())
    }

    @Test
    fun `persists trial notice seen through android data store`() = runBlocking {
        val source = DataStoreSettingsDataSource(store("settings_trial_notice"))
        assertNull(source.trialNoticeSeenFlow.first())
        source.setTrialNoticeSeen(true)
        assertEquals(true, source.trialNoticeSeenFlow.first())
        source.setTrialNoticeSeen(null)
        assertNull(source.trialNoticeSeenFlow.first())
    }

    @Test
    fun `settings repository uses default api endpoint when unset`() = runBlocking {
        val repository = SettingsRepository(DataStoreSettingsDataSource(store("settings_repository")))
        assertEquals(DEFAULT_API_ENDPOINT, repository.getApiEndpoint())
        repository.setApiEndpoint(CUSTOM_API_ENDPOINT)
        assertEquals(CUSTOM_API_ENDPOINT, repository.getApiEndpoint())
        repository.setApiEndpoint(null)
        assertEquals(DEFAULT_API_ENDPOINT, repository.getApiEndpoint())
    }

    @Test
    fun `existing timestamp and notice acknowledgements are preserved`() = runBlocking {
        val dataStore = store("recorded_trial")
        dataStore.edit {
            it[longPreferencesKey("trial_started_at")] = TRIAL_STARTED_AT
            it[booleanPreferencesKey("trial_notice_seen")] = true
            it[booleanPreferencesKey("trial_expiry_notice_seen")] = true
        }
        val source = DataStoreSettingsDataSource(dataStore)
        source.startTrialIfNeeded(TRIAL_STARTED_AT + 1)
        assertEquals(TRIAL_STARTED_AT, source.trialStartedAtFlow.first())
        assertEquals(true, source.trialNoticeSeenFlow.first())
        assertEquals(true, source.trialExpiryNoticeSeenFlow.first())
    }

    @Test
    fun `expired recorded trial is never restarted`() = runBlocking {
        val dataStore = store("expired_recorded_trial")
        dataStore.edit { it[longPreferencesKey("trial_started_at")] = 0L }
        val repository = SettingsRepository(DataStoreSettingsDataSource(dataStore))
        assertTrue(repository.trialStateFlow.first().isExpired)
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(0L, repository.getTrialStartedAt())
        assertFalse(repository.isTrialNoticePending())
    }

    @Test
    fun `trial start and expiry notice survive closing and reopening the store`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "trial_${System.nanoTime()}.preferences_pb")
        val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val firstStore = PreferenceDataStoreFactory.create(scope = firstScope) { file }
            val first = SettingsRepository(DataStoreSettingsDataSource(firstStore))
            first.startTrialIfNeeded(0L)
            first.markTrialExpiryNoticeSeen()
        } finally {
            firstScope.coroutineContext[Job]!!.cancelAndJoin()
        }

        val reopenedStore = PreferenceDataStoreFactory.create(scope = dataStoreScope) { file }
        val reopened = SettingsRepository(DataStoreSettingsDataSource(reopenedStore))
        reopened.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(0L, reopened.getTrialStartedAt())
        assertTrue(reopened.trialStateFlow.first().isExpired)
        assertTrue(reopened.trialExpiryNoticeSeenFlow.first())
    }

    @Test
    fun `concurrent readers and starts persist one timestamp atomically`() = runBlocking {
        val dataStore = store("concurrent_trial")
        fun source() = DataStoreSettingsDataSource(dataStore)
        val starts = (0L..50L).map { offset ->
            async(Dispatchers.Default) { source().startTrialIfNeeded(TRIAL_STARTED_AT + offset) }
        }
        val readers = (0..10).map {
            async(Dispatchers.Default) { source().trialStartedAtFlow.first() }
        }
        starts.awaitAll()
        val recorded = source().trialStartedAtFlow.first()!!
        assertTrue(recorded in TRIAL_STARTED_AT..TRIAL_STARTED_AT + 50)
        assertTrue(readers.awaitAll().all { it == null || it == recorded })
        source().startTrialIfNeeded(TRIAL_STARTED_AT + 100)
        assertEquals(recorded, source().trialStartedAtFlow.first())
    }

    @Test
    fun `failed write cannot start a trial`() = runBlocking {
        val dataStore = store("write_failure")
        val brokenStore = object : DataStore<Preferences> by dataStore {
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                throw IOException("disk full")
            }
        }
        val repository = SettingsRepository(DataStoreSettingsDataSource(brokenStore))
        try {
            repository.startTrialIfNeeded(TRIAL_STARTED_AT)
            fail("A failed transaction cannot start a trial")
        } catch (_: IOException) {
            assertNull(dataStore.data.first()[longPreferencesKey("trial_started_at")])
        }
    }

    @Test
    fun `read failure propagates without inventing an unstarted trial`() = runBlocking {
        val brokenStore = object : DataStore<Preferences> by store("read_failure") {
            override val data = flow<Preferences> { throw IOException("unreadable") }
        }
        try {
            DataStoreSettingsDataSource(brokenStore).trialStartedAtFlow.first()
            fail("An unreadable timestamp must not emit null")
        } catch (_: IOException) {
            // The caller handles storage failure.
        }
    }
}
