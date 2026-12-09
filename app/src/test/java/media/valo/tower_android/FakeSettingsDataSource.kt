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

package media.valo.tower_android

//
//  FakeSettingsDataSource.kt
//  Tower_Android
//

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import media.valo.tower_android.data.local.preferences.settings.SettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.TrialRecord

private const val API_ENDPOINT = "https://api.dev.tower-assist.de"

/**
 * A fake implementation of `SettingsDataSource`.
 *
 * This starts out with static (but reasonable) values and keeps anything put into it in memory.
 * Use `DummySettingsDataSource` where writes should be discarded instead.
 */
class FakeSettingsDataSource(
    isFreshInstall: Boolean = true,
    trialStartedAt: Long? = null
) : SettingsDataSource {

    private val apiEndpoint = MutableStateFlow<String?>(API_ENDPOINT)

    override val apiEndpointFlow: Flow<String?> = apiEndpoint

    override suspend fun setApiEndpoint(apiEndpoint: String?) {
        this.apiEndpoint.value = apiEndpoint
    }

    private val lastSeenNewsVersion = MutableStateFlow<String?>(null)

    override val lastSeenNewsVersionFlow: Flow<String?> = lastSeenNewsVersion

    override suspend fun setLastSeenNewsVersion(version: String?) {
        this.lastSeenNewsVersion.value = version
    }

    private val trialRecord = MutableStateFlow(
        TrialRecord(trialStartedAt, expiredWithoutStart = trialStartedAt == null && !isFreshInstall)
    )
    private val trialMutex = Mutex()

    override val trialRecordFlow: Flow<TrialRecord> = trialRecord

    override suspend fun startTrialIfNeeded(now: Long) {
        trialMutex.withLock {
            if (trialRecord.value.startedAt == null && !trialRecord.value.expiredWithoutStart) {
                trialRecord.value = TrialRecord(now, expiredWithoutStart = false)
            }
        }
    }

    private val trialNoticeSeen = MutableStateFlow<Boolean?>(null)

    override val trialNoticeSeenFlow: Flow<Boolean?> = trialNoticeSeen

    override suspend fun setTrialNoticeSeen(seen: Boolean?) {
        this.trialNoticeSeen.value = seen
    }

    private val trialExpiryNoticeSeen = MutableStateFlow<Boolean?>(null)

    override val trialExpiryNoticeSeenFlow: Flow<Boolean?> = trialExpiryNoticeSeen

    override suspend fun setTrialExpiryNoticeSeen(seen: Boolean?) {
        trialExpiryNoticeSeen.value = seen
    }

}
