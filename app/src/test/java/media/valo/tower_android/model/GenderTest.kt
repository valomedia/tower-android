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

package media.valo.tower_android.model

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

//
//  GenderTest.kt
//  Tower_Android
//

/**
 * Tests that the wording of a gender is localized without touching what is serialized or stored.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GenderTest {

    private fun labels(locale: Locale): List<String> {
        val context = ApplicationProvider.getApplicationContext<Context>()
            .createConfigurationContext(Configuration().apply { setLocale(locale) })
        return Gender.entries.map { context.getString(it.labelRes) }
    }

    @Test
    fun `labels each gender in English`() {
        assertEquals(listOf("Male", "Female", "Other"), labels(Locale.ENGLISH))
    }

    @Test
    fun `labels each gender in German`() {
        assertEquals(listOf("Männlich", "Weiblich", "Divers"), labels(Locale.GERMAN))
    }

    @Test
    fun `falls back to English for other languages`() {
        assertEquals(labels(Locale.ENGLISH), labels(Locale.FRENCH))
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun `keeps serial names and case names in every language`() {
        assertEquals(listOf("MALE", "FEMALE", "OTHER"), Gender.entries.map { it.name })
        assertEquals(listOf("MALE", "FEMALE", "OTHER"), Gender.entries.map { it.toString() })
        assertEquals(
            listOf("\"M\"", "\"F\"", "\"X\""),
            Gender.entries.map { Json.encodeToString(Gender.serializer(), it) }
        )
        assertEquals(Gender.FEMALE, Json.decodeFromString(Gender.serializer(), "\"F\""))
    }

}
