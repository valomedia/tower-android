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
import org.robolectric.Shadows.shadowOf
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

    @Test
    fun `persists api endpoint through android data store`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStore = createTemporaryPreferencesDataStore(
            context = context,
            scope = dataStoreScope,
            name = "robolectric_settings"
        )
        val dataSource = DataStoreSettingsDataSource(dataStore)

        assertNull(dataSource.apiEndpointFlow.first())

        dataSource.setApiEndpoint(CUSTOM_API_ENDPOINT)
        assertEquals(CUSTOM_API_ENDPOINT, dataSource.apiEndpointFlow.first())

        dataSource.setApiEndpoint(null)
        assertNull(dataSource.apiEndpointFlow.first())
    }

    @Test
    fun `persists last seen news version through android data store`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStore = createTemporaryPreferencesDataStore(
            context = context,
            scope = dataStoreScope,
            name = "robolectric_settings_news"
        )
        val dataSource = DataStoreSettingsDataSource(dataStore)

        assertNull(dataSource.lastSeenNewsVersionFlow.first())

        dataSource.setLastSeenNewsVersion(NEWS_VERSION)
        assertEquals(NEWS_VERSION, dataSource.lastSeenNewsVersionFlow.first())

        dataSource.setLastSeenNewsVersion(null)
        assertNull(dataSource.lastSeenNewsVersionFlow.first())
    }

    @Test
    fun `persists first trial start without allowing it to be replaced`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStore = createTemporaryPreferencesDataStore(
            context = context,
            scope = dataStoreScope,
            name = "robolectric_settings_trial"
        )
        val dataSource = DataStoreSettingsDataSource(dataStore, isFreshInstall = { true })

        assertNull(dataSource.trialStartedAtFlow.first())

        dataSource.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(TRIAL_STARTED_AT, dataSource.trialStartedAtFlow.first())

        dataSource.startTrialIfNeeded(TRIAL_STARTED_AT + 1)
        assertEquals(TRIAL_STARTED_AT, dataSource.trialStartedAtFlow.first())
    }

    @Test
    fun `persists trial notice seen through android data store`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStore = createTemporaryPreferencesDataStore(
            context = context,
            scope = dataStoreScope,
            name = "robolectric_settings_trial_notice"
        )
        val dataSource = DataStoreSettingsDataSource(dataStore)

        assertNull(dataSource.trialNoticeSeenFlow.first())

        dataSource.setTrialNoticeSeen(true)
        assertEquals(true, dataSource.trialNoticeSeenFlow.first())

        dataSource.setTrialNoticeSeen(null)
        assertNull(dataSource.trialNoticeSeenFlow.first())
    }

    @Test
    fun `settings repository uses default api endpoint when unset`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStore = createTemporaryPreferencesDataStore(
            context = context,
            scope = dataStoreScope,
            name = "robolectric_settings_repository"
        )
        val dataSource = DataStoreSettingsDataSource(dataStore)
        val repository = SettingsRepository(dataSource)

        assertEquals(DEFAULT_API_ENDPOINT, repository.getApiEndpoint())

        repository.setApiEndpoint(CUSTOM_API_ENDPOINT)
        assertEquals(CUSTOM_API_ENDPOINT, repository.getApiEndpoint())

        repository.setApiEndpoint(null)
        assertEquals(DEFAULT_API_ENDPOINT, repository.getApiEndpoint())
    }

    private fun store(name: String): DataStore<Preferences> = createTemporaryPreferencesDataStore(
        context = ApplicationProvider.getApplicationContext(),
        scope = dataStoreScope,
        name = name
    )

    private fun packageWithInstallTimes(firstInstall: Long, lastUpdate: Long): Context {
        val context = ApplicationProvider.getApplicationContext<Context>()
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.firstInstallTime = firstInstall
        info.lastUpdateTime = lastUpdate
        shadowOf(context.packageManager).installPackage(info)
        return context
    }

    @Test
    fun `equal package install and update times classify a fresh install before state emits`() = runBlocking {
        val context = packageWithInstallTimes(TRIAL_STARTED_AT, TRIAL_STARTED_AT)
        val dataStore = store("fresh_package")
        val repository = SettingsRepository(DataStoreSettingsDataSource(dataStore, context))

        assertNull(repository.trialStateFlow.first().remainingDays)
        assertEquals(true, dataStore.data.first()[booleanPreferencesKey("trial_eligible")])
        assertNull(repository.getTrialStartedAt())
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(TRIAL_STARTED_AT, repository.getTrialStartedAt())
    }

    @Test
    fun `updated package with empty preferences is expired even before a call`() = runBlocking {
        val context = packageWithInstallTimes(TRIAL_STARTED_AT, TRIAL_STARTED_AT + 1)
        val dataStore = store("upgraded_package")
        val repository = SettingsRepository(DataStoreSettingsDataSource(dataStore, context))

        assertTrue(repository.trialStateFlow.first().isExpired)
        assertEquals(false, dataStore.data.first()[booleanPreferencesKey("trial_eligible")])
        repository.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertNull(repository.getTrialStartedAt())
        assertFalse(repository.isTrialNoticePending())
    }

    @Test
    fun `missing package timestamps are conservatively expired`() = runBlocking {
        val context = packageWithInstallTimes(0, 0)
        val repository = SettingsRepository(DataStoreSettingsDataSource(store("unknown_package"), context))
        assertTrue(repository.trialStateFlow.first().isExpired)
    }

    @Test
    fun `first call migrates upgrade before attempting to start without any flow collector`() = runBlocking {
        val dataStore = store("start_before_read")
        val dataSource = DataStoreSettingsDataSource(dataStore, isFreshInstall = { false })
        dataSource.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(TrialRecord(null, true), dataSource.trialRecordFlow.first())
        assertEquals(false, dataStore.data.first()[booleanPreferencesKey("trial_eligible")])
    }

    @Test
    fun `migration preserves recorded timestamps and existing notice acknowledgements`() = runBlocking {
        val dataStore = store("recorded_trial")
        dataStore.edit {
            it[longPreferencesKey("trial_started_at")] = TRIAL_STARTED_AT
            it[booleanPreferencesKey("trial_notice_seen")] = true
        }
        val dataSource = DataStoreSettingsDataSource(dataStore, isFreshInstall = {
            error("Recorded trials must not be reclassified")
        })
        val clock = FakeTrialClock(TRIAL_STARTED_AT)
        val repository = SettingsRepository(dataSource, clock)
        assertEquals(10, repository.trialStateFlow.first().remainingDays)
        assertEquals(true, dataSource.trialNoticeSeenFlow.first())
        dataSource.startTrialIfNeeded(TRIAL_STARTED_AT + 1)
        assertEquals(TRIAL_STARTED_AT, repository.getTrialStartedAt())

        clock.advanceTo(TRIAL_STARTED_AT + media.valo.tower_android.model.TRIAL_DURATION_MILLIS)
        assertTrue(repository.trialStateFlow.first().isExpired)
        assertEquals(TRIAL_STARTED_AT, repository.getTrialStartedAt())
    }

    @Test
    fun `expired recorded trial is never replaced or offered a new trial`() = runBlocking {
        val dataStore = store("expired_recorded_trial")
        dataStore.edit { it[longPreferencesKey("trial_started_at")] = TRIAL_STARTED_AT }
        val repository = SettingsRepository(
            DataStoreSettingsDataSource(dataStore, isFreshInstall = { true }),
            FakeTrialClock(TRIAL_STARTED_AT + media.valo.tower_android.model.TRIAL_DURATION_MILLIS)
        )
        assertTrue(repository.trialStateFlow.first().isExpired)
        repository.startTrialIfNeeded(TRIAL_STARTED_AT + 100_000)
        assertEquals(TRIAL_STARTED_AT, repository.getTrialStartedAt())
        assertFalse(repository.isTrialNoticePending())
    }

    @Test
    fun `fresh migration is idempotent and remains eligible after a package update`() = runBlocking {
        val dataStore = store("idempotent_fresh")
        val fresh = DataStoreSettingsDataSource(dataStore, isFreshInstall = { true })
        assertEquals(TrialRecord(null, false), fresh.trialRecordFlow.first())

        val upgraded = DataStoreSettingsDataSource(dataStore, isFreshInstall = { false })
        assertEquals(TrialRecord(null, false), upgraded.trialRecordFlow.first())
        upgraded.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(TRIAL_STARTED_AT, fresh.trialStartedAtFlow.first())
    }

    @Test
    fun `expired upgrade migration remains expired even if later classified as fresh`() = runBlocking {
        val dataStore = store("idempotent_expired")
        val upgrade = DataStoreSettingsDataSource(dataStore, isFreshInstall = { false })
        assertEquals(TrialRecord(null, true), upgrade.trialRecordFlow.first())
        val later = DataStoreSettingsDataSource(dataStore, isFreshInstall = { true })
        later.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(TrialRecord(null, true), later.trialRecordFlow.first())
    }

    @Test
    fun `migration marker and expiry notice survive closing and reopening the store`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "trial_${System.nanoTime()}.preferences_pb")
        val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val firstStore = PreferenceDataStoreFactory.create(scope = firstScope) { file }
            val first = SettingsRepository(DataStoreSettingsDataSource(firstStore) { false })
            assertTrue(first.trialStateFlow.first().isExpired)
            first.markTrialExpiryNoticeSeen()
        } finally {
            firstScope.coroutineContext[Job]!!.cancelAndJoin()
        }

        val reopenedStore = PreferenceDataStoreFactory.create(scope = dataStoreScope) { file }
        val reopened = SettingsRepository(DataStoreSettingsDataSource(reopenedStore) { true })
        reopened.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertNull(reopened.getTrialStartedAt())
        assertTrue(reopened.trialStateFlow.first().isExpired)
        assertTrue(reopened.trialExpiryNoticeSeenFlow.first())
    }

    @Test
    fun `concurrent migration readers and starts persist one timestamp atomically`() = runBlocking {
        val dataStore = store("concurrent_trial")
        var classifications = 0
        fun source() = DataStoreSettingsDataSource(dataStore) { classifications++; true }
        val starts = (0L..50L).map { offset ->
            async(Dispatchers.Default) { source().startTrialIfNeeded(TRIAL_STARTED_AT + offset) }
        }
        val readers = (0..10).map {
            async(Dispatchers.Default) { source().trialRecordFlow.first() }
        }
        starts.awaitAll()
        assertTrue(readers.awaitAll().none { it.expiredWithoutStart })
        val recorded = source().trialRecordFlow.first().startedAt!!
        assertTrue(recorded in TRIAL_STARTED_AT..TRIAL_STARTED_AT + 50)
        assertEquals(1, classifications)
        source().startTrialIfNeeded(TRIAL_STARTED_AT + 100)
        assertEquals(recorded, source().trialRecordFlow.first().startedAt)
    }

    @Test
    fun `package lookup failure persists conservative expiry instead of inventing a trial`() = runBlocking {
        val dataStore = store("package_error")
        val dataSource = DataStoreSettingsDataSource(dataStore) { throw IOException("package unavailable") }
        dataSource.startTrialIfNeeded(TRIAL_STARTED_AT)
        assertEquals(TrialRecord(null, true), dataSource.trialRecordFlow.first())
        assertEquals(false, dataStore.data.first()[booleanPreferencesKey("trial_eligible")])
    }

    @Test
    fun `migration write failure emits no state and cannot start a trial`() = runBlocking {
        val dataStore = store("migration_failure")
        val brokenStore = object : DataStore<Preferences> by dataStore {
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                throw IOException("disk full")
            }
        }
        val repository = SettingsRepository(DataStoreSettingsDataSource(brokenStore) { true })
        try {
            repository.trialStateFlow.first()
            fail("Migration must be durable before emitting trial state")
        } catch (_: IOException) {
            assertNull(dataStore.data.first()[booleanPreferencesKey("trial_eligible")])
        }
        try {
            repository.startTrialIfNeeded(TRIAL_STARTED_AT)
            fail("A failed transaction cannot start a trial")
        } catch (_: IOException) {
            assertNull(dataStore.data.first()[longPreferencesKey("trial_started_at")])
        }
    }

}
