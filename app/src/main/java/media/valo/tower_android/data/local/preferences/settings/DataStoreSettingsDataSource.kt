/******************************************************************************
 * Copyright (c) 2024-2026 valo.media GmbH                                    *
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
//  DataStoreSettingsDataSource.kt
//  Tower_Android
//

import android.content.Context
import android.content.pm.PackageManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import media.valo.tower_android.utils.SettingsDataStore
import media.valo.tower_android.utils.get
import media.valo.tower_android.utils.set
import javax.inject.Inject

/**
 * A `SettingsDataSource` backed by a `DataStore`.
 *
 * @param dataStore `DataStore` dependency.
 */
class DataStoreSettingsDataSource(
    private val dataStore: DataStore<Preferences>,
    private val isFreshInstall: () -> Boolean = { false }
) : SettingsDataSource {

    @Inject
    constructor(
        @SettingsDataStore dataStore: DataStore<Preferences>,
        @ApplicationContext context: Context
    ) : this(dataStore, {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(0)
        )
        info.firstInstallTime > 0 && info.firstInstallTime == info.lastUpdateTime
    })

    private val apiEndpointKey: Preferences.Key<String> = stringPreferencesKey("api_endpoint")

    override val apiEndpointFlow: Flow<String?> = dataStore.get(apiEndpointKey)

    override suspend fun setApiEndpoint(apiEndpoint: String?) =
        dataStore.set(apiEndpointKey, apiEndpoint)

    private val lastSeenNewsVersionKey: Preferences.Key<String> =
        stringPreferencesKey("last_seen_news_version")

    override val lastSeenNewsVersionFlow: Flow<String?> = dataStore.get(lastSeenNewsVersionKey)

    override suspend fun setLastSeenNewsVersion(version: String?) =
        dataStore.set(lastSeenNewsVersionKey, version)

    private val trialStartedAtKey: Preferences.Key<Long> = longPreferencesKey("trial_started_at")

    // Absent means unmigrated; false means an expired upgrade, not an unstarted trial.
    private val trialEligibleKey = booleanPreferencesKey("trial_eligible")

    override val trialRecordFlow: Flow<TrialRecord> = flow {
        dataStore.edit { migrateTrial(it) }
        emitAll(dataStore.data.map { preferences ->
            val startedAt = preferences[trialStartedAtKey]
            TrialRecord(
                startedAt = startedAt,
                expiredWithoutStart = startedAt == null && preferences[trialEligibleKey] != true
            )
        }.distinctUntilChanged())
    }

    override suspend fun startTrialIfNeeded(now: Long) {
        dataStore.edit { preferences ->
            migrateTrial(preferences)
            if (preferences[trialEligibleKey] == true && preferences[trialStartedAtKey] == null) {
                preferences[trialStartedAtKey] = now
            }
        }
    }

    private fun migrateTrial(preferences: MutablePreferences) {
        if (preferences[trialEligibleKey] != null) return
        // A recorded timestamp is always authoritative, even on an upgraded package.
        // Package lookup failures are conservatively ineligible; storage failures propagate.
        val eligible = preferences[trialStartedAtKey] != null || try {
            isFreshInstall()
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            false
        }
        preferences[trialEligibleKey] = eligible
    }

    private val trialNoticeSeenKey: Preferences.Key<Boolean> =
        booleanPreferencesKey("trial_notice_seen")

    override val trialNoticeSeenFlow: Flow<Boolean?> = dataStore.get(trialNoticeSeenKey)

    override suspend fun setTrialNoticeSeen(seen: Boolean?) =
        dataStore.set(trialNoticeSeenKey, seen)

    private val trialExpiryNoticeSeenKey = booleanPreferencesKey("trial_expiry_notice_seen")

    override val trialExpiryNoticeSeenFlow: Flow<Boolean?> = dataStore.get(trialExpiryNoticeSeenKey)

    override suspend fun setTrialExpiryNoticeSeen(seen: Boolean?) =
        dataStore.set(trialExpiryNoticeSeenKey, seen)

}
