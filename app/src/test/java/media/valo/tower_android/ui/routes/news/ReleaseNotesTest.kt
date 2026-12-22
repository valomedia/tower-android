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
import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.fromHtml
import androidx.test.core.app.ApplicationProvider
import media.valo.tower_android.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

//
//  ReleaseNotesTest.kt
//  Tower_Android
//

/**
 * The notice about the service becoming chargeable, in the wording it was signed off in.
 */
private const val PRICING_NOTICE =
    "<b>Wichtige Info</b>: Der Fernassistenzservice wird bald kostenpflichtig. Fünf Minuten " +
            "Fernassistenz pro Monat werden weiterhin kostenlos sein. Zu den genauen Preisen " +
            "und Konditionen informieren wir dich über unsere üblichen Kanäle und natürlich " +
            "auch in der App."

/** Every release that has release notes, newest first, as it was before the notes were translated. */
private val HISTORY = listOf(
    "1.7.0", "1.6.0", "1.5.0", "1.4.1", "1.4.0", "1.3.0", "1.2.0", "1.1.1", "1.1.0", "1.0.0"
)

/**
 * Tests for the release notes the app ships with, in every language it ships them in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ReleaseNotesTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** The application context's resources, but for [locale]. */
    private fun contextFor(locale: Locale): Context =
        context.createConfigurationContext(Configuration().apply { setLocale(locale) })

    private fun ReleaseNotes.html(locale: Locale): String =
        contextFor(locale).getString(changes)

    private fun String.links(): List<String> =
        AnnotatedString.fromHtml(this).getLinkAnnotations(0, Int.MAX_VALUE)
            .map { (it.item as LinkAnnotation.Url).url }

    @Test
    fun `announces the pricing change on the release that carries it`() {
        val announcement = releaseNotes.single { it.html(Locale.GERMAN).contains(PRICING_NOTICE) }

        assertEquals("1.2.0", announcement.version)
    }

    @Test
    fun `has something to say about every release it lists`() {
        assertEquals(releaseNotes.first().version, newestNewsVersion)
        for (locale in listOf(Locale.ENGLISH, Locale.GERMAN)) {
            for (notes in releaseNotes) {
                assertTrue(
                    "${notes.version} must say what changed in $locale",
                    notes.html(locale).isNotBlank()
                )
            }
        }
    }

    @Test
    fun `keeps the whole history with every release in both languages`() {
        assertEquals(HISTORY, releaseNotes.map { it.version })
        assertEquals(
            listOf(
                R.string.release_notes_1_7_0, R.string.release_notes_1_6_0,
                R.string.release_notes_1_5_0, R.string.release_notes_1_4_1,
                R.string.release_notes_1_4_0, R.string.release_notes_1_3_0,
                R.string.release_notes_1_2_0, R.string.release_notes_1_1_1,
                R.string.release_notes_1_1_0, R.string.release_notes_1_0_0
            ),
            releaseNotes.map { it.changes }
        )
        assertEquals(releaseNotes.size, releaseNotes.map { it.changes }.toSet().size)
    }

    @Test
    fun `resolves the html of each release in the language of the device`() {
        val newest = releaseNotes.first()

        assertTrue(newest.html(Locale.ENGLISH).startsWith("You can now redeem vouchers"))
        assertTrue(newest.html(Locale.GERMAN).startsWith("Gutscheine kannst du jetzt"))
        // Anything that is not translated falls back to the English default.
        assertEquals(newest.html(Locale.ENGLISH), newest.html(Locale.FRENCH))
    }

    @Test
    fun `keeps the markup as html until it is rendered`() {
        for (locale in listOf(Locale.ENGLISH, Locale.GERMAN)) {
            val bold = releaseNotes.single { it.version == "1.4.1" }.html(locale)

            assertTrue("$locale: $bold", bold.startsWith("<b>"))
            assertTrue("$locale: $bold", bold.contains("</b><br><br>"))
            assertFalse("$locale: $bold", AnnotatedString.fromHtml(bold).text.contains("<"))
        }
    }

    @Test
    fun `keeps the links of the release notes in every language`() {
        val expected = mapOf(
            "1.7.0" to listOf("mailto:info@tower-assist.de"),
            "1.3.0" to listOf("https://tower-assist.de/app")
        )

        for (locale in listOf(Locale.ENGLISH, Locale.GERMAN)) {
            for (notes in releaseNotes) {
                assertEquals(
                    "${notes.version} in $locale",
                    expected[notes.version].orEmpty(),
                    notes.html(locale).links()
                )
            }
        }
    }

    @Test
    fun `translations keep the structure of the original notes`() {
        val tag = Regex("</?(b|u|a|br)\\b[^>]*>")
        for (notes in releaseNotes) {
            val german = tag.findAll(notes.html(Locale.GERMAN)).map { it.value }.toList()
            val english = tag.findAll(notes.html(Locale.ENGLISH)).map { it.value }.toList()

            assertEquals(notes.version, german, english)
        }
    }

}
