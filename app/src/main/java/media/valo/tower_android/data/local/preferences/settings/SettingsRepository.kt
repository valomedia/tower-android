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
//  SettingsRepository.kt
//  Tower_Android
//

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import media.valo.tower_android.model.TrialState
import javax.inject.Inject

private const val DEFAULT_API_ENDPOINT = "https://api.tower-assist.de"

/**
 * Repository for application-wide settings.
 *
 * @param settingsDataSource    `SettingsDataSource` dependency.
 */
class SettingsRepository @Inject constructor(
    private val settingsDataSource: SettingsDataSource
) {

    /**
     * A flow that emits the api endpoint for the TOWER api every time it is updated.
     *
     * This will emit the new api endpoint to use for connections to the TOWER backend each time the
     * api endpoint is set. When the api endpoint is unset, it will emit `null`.
     */
    val apiEndpointFlow: Flow<String> = settingsDataSource.apiEndpointFlow.map { apiEndpoint ->
        apiEndpoint ?: DEFAULT_API_ENDPOINT
    }

    /**
     * Get the api endpoint for the TOWER api (if any).
     *
     * @return The api endpoint for connections to the TOWER backend, or `null` if it is unset.
     */
    suspend fun getApiEndpoint(): String = apiEndpointFlow.firstOrNull() ?: DEFAULT_API_ENDPOINT

    /**
     * Change the api endpoint for the TOWER api.
     *
     * This is used to update the api endpoint to use for connections to the TOWER backend (such as
     * when switching between the development and production environments).
     *
     * @param apiEndpoint   The new api endpoint to set, or `null` to unset the api endpoint.
     */
    suspend fun setApiEndpoint(apiEndpoint: String?) =
        settingsDataSource.setApiEndpoint(apiEndpoint)

    /**
     * Get the version whose news the user has seen (if any).
     *
     * @return The recorded version, or `null` if the news have never been shown.
     */
    suspend fun getLastSeenNewsVersion(): String? =
        settingsDataSource.lastSeenNewsVersionFlow.firstOrNull()

    /**
     * Change the version whose news the user has seen.
     *
     * @param version   The version to record, or `null` to unset it.
     */
    suspend fun setLastSeenNewsVersion(version: String?) =
        settingsDataSource.setLastSeenNewsVersion(version)

    /**
     * First connected call's time in epoch milliseconds, or `null` before trial start.
     * Storage failures propagate to the collector.
     */
    val trialStartedAtFlow: Flow<Long?> = settingsDataSource.trialStartedAtFlow

    /**
     * Read the persisted start and calculate the local trial snapshot for presentation.
     * Storage failures propagate to the caller.
     *
     * @param now Wall-clock time in milliseconds since the epoch.
     */
    suspend fun getTrialState(now: Long = System.currentTimeMillis()): TrialState =
        TrialState.at(getTrialStartedAt(), now)

    /**
     * Emit trial snapshots on collection and whenever the persisted start changes.
     * Each snapshot uses the current wall clock and rounds remaining days up.
     * Consumers recollect on screen entry or foreground to account for elapsed time.
     * Storage failures propagate to the collector.
     */
    val trialStateFlow: Flow<TrialState> = trialStartedAtFlow.map { startedAt ->
        TrialState.at(startedAt, System.currentTimeMillis())
    }.distinctUntilChanged()

    /** Expiry-reminder acknowledgement, with an unset preference mapped to `false`. */
    val trialExpiryNoticeSeenFlow: Flow<Boolean> =
        settingsDataSource.trialExpiryNoticeSeenFlow.map { it == true }.distinctUntilChanged()

    /**
     * Read the first persisted trial-start value, propagating storage failures.
     *
     * @return The start as milliseconds since the epoch, or `null` if the trial has yet to start.
     */
    suspend fun getTrialStartedAt(): Long? = trialStartedAtFlow.first()

    /**
     * Record the trial start when the first call connects to an assistant.
     * The data source atomically preserves any previously recorded start across later calls.
     *
     * @param now Connection time in milliseconds since the epoch,
     * recorded if the trial has yet to start.
     */
    suspend fun startTrialIfNeeded(now: Long) = settingsDataSource.startTrialIfNeeded(now)

    /**
     * Whether the user has yet to be told that their first call started the free trial.
     *
     * This is `true` from the moment the trial starts until the notice is seen or the trial expires.
     * A first call ending out of sight leaves its notice pending for the next startup
     * while the trial remains active.
     *
     * @param now Wall-clock time in milliseconds since the epoch.
     * @return Whether the notice is still owed to the user.
     */
    suspend fun isTrialNoticePending(now: Long = System.currentTimeMillis()): Boolean =
        settingsDataSource.trialNoticeSeenFlow.first() != true &&
            (getTrialState(now).remainingDays ?: 0) > 0

    /**
     * Record presentation of the first-call trial notice, clearing its pending status.
     * Call after the notice has been shown; write failures propagate to the caller.
     */
    suspend fun markTrialNoticeSeen() = settingsDataSource.setTrialNoticeSeen(true)

    /**
     * Record expiry-reminder presentation or free continuation after expiry.
     * This acknowledgement is independent of the first-call notice;
     * write failures propagate to the caller.
     */
    suspend fun markTrialExpiryNoticeSeen() = settingsDataSource.setTrialExpiryNoticeSeen(true)

}
