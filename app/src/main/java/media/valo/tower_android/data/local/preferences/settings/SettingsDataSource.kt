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
//  SettingsDataSource.kt
//  Tower_Android
//

import kotlinx.coroutines.flow.Flow

/**
 * A data source for application-wide settings.
 */
interface SettingsDataSource {

    /**
     * A `Flow` that emits the api endpoint for the TOWER api every time it is updated.
     *
     * This will emit the new api endpoint to use for connections to the TOWER backend each time the
     * api endpoint is set. When the api endpoint is unset, it will emit `null`.
     */
    val apiEndpointFlow: Flow<String?>

    /**
     * Change the api endpoint for the TOWER api.
     *
     * This is used to update the api endpoint to use for connections to the TOWER backend (such as
     * when switching between the development and production environments).
     *
     * @param apiEndpoint   The new api endpoint to set, or `null` to unset the api endpoint.
     */
    suspend fun setApiEndpoint(apiEndpoint: String?)

    /**
     * A `Flow` that emits the version whose news the user has seen every time it is updated.
     *
     * This is the version the news screen was last shown for. It is recorded once a start has
     * passed every startup gate, and is what the news screen is suppressed on for later starts.
     * When it is unset, such as on a fresh install or after the app data has been cleared, this
     * will emit `null`.
     */
    val lastSeenNewsVersionFlow: Flow<String?>

    /**
     * Change the version whose news the user has seen.
     *
     * @param version   The version to record, or `null` to unset it.
     */
    suspend fun setLastSeenNewsVersion(version: String?)

    /**
     * Emit the first call's connection time in milliseconds since the epoch.
     * `null` means the trial has yet to start,
     * including installs awaiting their first connected call since trial tracking was introduced.
     * Storage failures propagate to the collector.
     */
    val trialStartedAtFlow: Flow<Long?>

    /**
     * Atomically record the first connected call, preserving any existing start time.
     * Concurrent calls retain the timestamp of the first successful write.
     *
     * @param now Connection time in milliseconds since the epoch.
     */
    suspend fun startTrialIfNeeded(now: Long)

    /**
     * Emit whether pricing has shown the first-call trial notice.
     * Presentation is recorded independently of the trial start.
     * A call ending out of sight, such as in picture-in-picture,
     * leaves the notice pending for the next startup while the trial is active.
     * `null` and `false` both mean the notice is still unseen.
     */
    val trialNoticeSeenFlow: Flow<Boolean?>

    /**
     * Change whether the user has been told about the free trial.
     *
     * @param seen  Whether the notice has been shown, or `null` to unset it.
     */
    suspend fun setTrialNoticeSeen(seen: Boolean?)

    /**
     * Emit whether the expiry reminder has been presented or free continuation chosen after expiry.
     * This acknowledgement is independent of [trialNoticeSeenFlow].
     * `null` and `false` both leave the reminder pending.
     */
    val trialExpiryNoticeSeenFlow: Flow<Boolean?>

    /**
     * Change the persisted expiry-reminder acknowledgement.
     *
     * @param seen Whether expiry has been acknowledged, or `null` to unset it.
     */
    suspend fun setTrialExpiryNoticeSeen(seen: Boolean?)

}
