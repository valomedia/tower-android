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
//  DummySettingsDataSource.kt
//  Tower_Android
//

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Preview settings for a fresh install awaiting its first connected call.
 * The API endpoint emits an empty string; other preferences emit `null`.
 * Writes leave that fixed preview state unchanged.
 */
class DummySettingsDataSource : SettingsDataSource {

    override val apiEndpointFlow: Flow<String?> = flow { emit("") }

    override suspend fun setApiEndpoint(apiEndpoint: String?) = Unit

    override val lastSeenNewsVersionFlow: Flow<String?> = flow { emit(null) }

    override suspend fun setLastSeenNewsVersion(version: String?) = Unit

    override val trialStartedAtFlow: Flow<Long?> = flow { emit(null) }

    override suspend fun startTrialIfNeeded(now: Long) = Unit

    override val trialNoticeSeenFlow: Flow<Boolean?> = flow { emit(null) }

    override suspend fun setTrialNoticeSeen(seen: Boolean?) = Unit

    override val trialExpiryNoticeSeenFlow: Flow<Boolean?> = flow { emit(null) }

    override suspend fun setTrialExpiryNoticeSeen(seen: Boolean?) = Unit

}
