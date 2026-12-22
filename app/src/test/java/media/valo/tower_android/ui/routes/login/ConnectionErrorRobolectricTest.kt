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


package media.valo.tower_android.ui.routes.login

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.navigation.compose.rememberNavController
import media.valo.tower_android.ENGLISH
import media.valo.tower_android.GERMAN
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

//
//  ConnectionErrorRobolectricTest.kt
//  Tower_Android
//

private const val ENGLISH_MESSAGE =
    "Please check that you are connected to the internet and that you have installed the latest " +
            "version of the Tower Assist app. If the problem persists, try again later or " +
            "contact our support: feedback@tower-assist.de"

private const val GERMAN_MESSAGE =
    "Bitte überprüfe ob du mit dem Internet verbunden bist, und die aktuelle Version der " +
            "Tower-Assist-App installiert hast. Wenn das Problem weiterhin auftritt, versuche es " +
            "später erneut, oder wende dich an unseren Support: feedback@tower-assist.de"

/**
 * Tests for the connection error message and the support address it links to.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ConnectionErrorRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /** The message as rendered, with its text and links, as exposed to accessibility services. */
    private fun renderedMessage(expectedText: String): AnnotatedString {
        composeTestRule.setContent { ConnectionError(navController = rememberNavController()) }
        composeTestRule.waitForIdle()
        return composeTestRule.onNodeWithText(expectedText)
            .fetchSemanticsNode().config[SemanticsProperties.Text].single()
    }

    private fun assertMessageLinksToSupport(message: String, rendered: AnnotatedString) {
        val links = rendered.getLinkAnnotations(0, rendered.length)

        assertEquals(message, rendered.text)
        assertEquals(1, links.size)
        assertEquals("mailto:feedback@tower-assist.de", (links.single().item as LinkAnnotation.Url).url)
        assertEquals("feedback@tower-assist.de", rendered.text.substring(links.single().start, links.single().end))
    }

    @Test
    @Config(qualifiers = ENGLISH)
    fun `shows the complete English message with the support address linked`() {
        assertMessageLinksToSupport(ENGLISH_MESSAGE, renderedMessage(ENGLISH_MESSAGE))
    }

    @Test
    @Config(qualifiers = GERMAN)
    fun `shows the complete German message with the support address linked`() {
        assertMessageLinksToSupport(GERMAN_MESSAGE, renderedMessage(GERMAN_MESSAGE))
    }

}
