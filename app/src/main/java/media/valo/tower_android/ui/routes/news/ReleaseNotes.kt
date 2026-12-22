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

package media.valo.tower_android.ui.routes.news

import androidx.annotation.StringRes
import media.valo.tower_android.R

//
//  ReleaseNotes.kt
//  Tower_Android
//

/**
 * What changed for the user in one release of the app.
 *
 * The notes are kept in string resources, one per language, so that the history of the app can be
 * read in the language of the device.
 * The resource holds html that is only rendered once the resource has been resolved.
 *
 * @param version   The version the changes were released in.
 *                  Version numbers are not translated.
 * @param changes   The string resource with what changed, as html.
 */
data class ReleaseNotes(
    val version: String,
    @param:StringRes val changes: Int
)

/**
 * The release notes shown on the news screen, newest first.
 *
 * These are written for the user, so a release only belongs here if it changed something the user
 * can notice, and the entries say what the user gets rather than what we did. The technical record
 * of every release lives in the GitHub releases instead.
 */
val releaseNotes: List<ReleaseNotes> = listOf(
    ReleaseNotes(version = "1.7.0", changes = R.string.release_notes_1_7_0),
    ReleaseNotes(version = "1.6.0", changes = R.string.release_notes_1_6_0),
    ReleaseNotes(version = "1.5.0", changes = R.string.release_notes_1_5_0),
    ReleaseNotes(version = "1.4.1", changes = R.string.release_notes_1_4_1),
    ReleaseNotes(version = "1.4.0", changes = R.string.release_notes_1_4_0),
    ReleaseNotes(version = "1.3.0", changes = R.string.release_notes_1_3_0),
    ReleaseNotes(version = "1.2.0", changes = R.string.release_notes_1_2_0),
    ReleaseNotes(version = "1.1.1", changes = R.string.release_notes_1_1_1),
    ReleaseNotes(version = "1.1.0", changes = R.string.release_notes_1_1_0),
    ReleaseNotes(version = "1.0.0", changes = R.string.release_notes_1_0_0)
)

/**
 * The version of the newest release notes.
 *
 * This is the newest version the news screen has something to say about, and not the version of
 * the app. A release without user-visible changes has no release notes, and so does not put up a
 * news screen with nothing to report on it.
 */
val newestNewsVersion: String = releaseNotes.first().version
