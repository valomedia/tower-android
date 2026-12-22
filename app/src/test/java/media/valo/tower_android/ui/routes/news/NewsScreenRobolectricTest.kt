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

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import media.valo.tower_android.GERMAN
import media.valo.tower_android.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

//
//  NewsScreenRobolectricTest.kt
//  Tower_Android
//

/**
 * Tests for what the news screen puts on the screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = GERMAN)
class NewsScreenRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /**
     * Show the news screen for a set of release notes.
     *
     * @param notes The release notes to show.
     */
    private fun showNews(notes: List<ReleaseNotes> = releaseNotes) {
        composeTestRule.setContent {
            NewsScreen(notes = notes, modifier = Modifier.fillMaxSize())
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `shows every version in the changelog and not just the newest`() {
        showNews()

        for (notes in releaseNotes) {
            composeTestRule.onNodeWithText(notes.version).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `scrolls down to the notes of the oldest version`() {
        showNews()

        composeTestRule
            .onNodeWithText("Die erste Version von TOWER Fernassistenz.", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `renders the markup in the notes rather than showing it`() {
        showNews(listOf(ReleaseNotes(version = "1.4.1", changes = R.string.release_notes_1_4_1)))

        composeTestRule
            .onNodeWithText("Neu: Minutenpakete und Open Source", substring = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("<b>", substring = true).assertDoesNotExist()
    }

    @Test
    fun `shows the release notes the app ships with by default`() {
        composeTestRule.setContent { NewsScreen(modifier = Modifier.fillMaxSize()) }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(newestNewsVersion).performScrollTo().assertIsDisplayed()
    }

}
