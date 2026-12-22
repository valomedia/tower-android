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

package media.valo.tower_android.ui

import media.valo.tower_android.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

//
//  LocalizationResourcesTest.kt
//  Tower_Android
//

/** A string or plurals resource as written in a `strings.xml`. */
private data class Entry(val translatable: Boolean, val formats: List<String>)

/**
 * Tests that every user-facing string exists in each supported language and is formatted alike.
 *
 * These read the resource files directly, so that a missing or malformed translation fails here
 * and not on a device with another language.
 */
class LocalizationResourcesTest {

    private val main = File("src/main")
    private val res = File(main, "res")

    private fun Element.children(tag: String): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
            .filter { it.tagName == tag }

    /** The format specifiers of a text, such as `%1$s` or `%d`, in order. */
    private fun String.formats(): List<String> =
        Regex("%(\\d+\\$)?[sd]").findAll(this).map { it.value }.toList()

    private fun parse(dir: String): Pair<Map<String, Entry>, Map<String, Map<String, String>>> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(res, "$dir/strings.xml")).documentElement
        val strings = root.children("string").associate {
            it.getAttribute("name") to Entry(
                translatable = it.getAttribute("translatable") != "false",
                formats = it.textContent.formats()
            )
        }
        val plurals = root.children("plurals").associate { plural ->
            plural.getAttribute("name") to plural.children("item").associate {
                it.getAttribute("quantity") to it.textContent
            }
        }
        return strings to plurals
    }

    private val english = parse("values")
    private val german = parse("values-de")

    private fun fields(type: Class<*>): Set<String> = type.fields.map { it.name }.toSet()

    @Test
    fun `every string resource is declared in the English default`() {
        assertEquals(fields(R.string::class.java), english.first.keys)
        assertEquals(fields(R.plurals::class.java), english.second.keys)
    }

    @Test
    fun `German translates every string that is not marked untranslatable`() {
        val translatable = english.first.filterValues { it.translatable }.keys
        val untranslatable = english.first.filterValues { !it.translatable }.keys

        assertEquals(translatable, german.first.keys)
        assertTrue(german.first.keys.intersect(untranslatable).isEmpty())
        assertEquals(english.second.keys, german.second.keys)
    }

    @Test
    fun `German formats arguments exactly like English`() {
        for ((name, entry) in english.first.filterValues { it.translatable }) {
            assertEquals("format arguments of $name", entry.formats.sorted(), german.first.getValue(name).formats.sorted())
        }
        for ((name, englishForms) in english.second) {
            val germanForms = german.second.getValue(name)
            // Compared per form, so a form may only leave out its quantity (such as "one person")
            // if the other language leaves it out of the same form, too.
            for (form in englishForms.keys.union(germanForms.keys)) {
                assertEquals(
                    "format arguments of $name ($form)",
                    englishForms.getValue(form).formats().sorted(),
                    germanForms.getValue(form).formats().sorted()
                )
            }
        }
    }

    @Test
    fun `every plural distinguishes one from other in both languages`() {
        for (plurals in listOf(english.second, german.second)) {
            for ((name, forms) in plurals) {
                assertEquals("forms of $name", setOf("one", "other"), forms.keys)
            }
        }
    }

    @Test
    fun `plural messages show their quantity in the plural form`() {
        for ((language, plurals) in mapOf("English" to english.second, "German" to german.second)) {
            for ((name, forms) in plurals) {
                assertTrue(
                    "$name shows its quantity in $language",
                    forms.getValue("other").formats().isNotEmpty()
                )
            }
        }
    }

    @Test
    fun `English default contains no German wording`() {
        val umlauts = Regex("[äöüÄÖÜß„]")
        val english = File(res, "values/strings.xml").readText()

        assertTrue(umlauts.findAll(english).map { it.value }.toList().isEmpty())
    }

    @Test
    fun `release notes are translated for every release`() {
        val names = fields(R.string::class.java).filter { it.startsWith("release_notes_") }

        assertEquals(10, names.size)
        for (name in names) {
            assertTrue(name, name in german.first.keys)
        }
    }

    @Test
    fun `the supported locales are the languages that are translated`() {
        val config = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(res, "xml/locales_config.xml")).documentElement
        val locales = config.children("locale").map { it.getAttribute("android:name") }
        val translated = res.listFiles { file -> file.name.startsWith("values-") }!!
            .filter { File(it, "strings.xml").exists() }
            .map { it.name.removePrefix("values-") }

        assertEquals(listOf("en", "de"), locales)
        assertEquals(translated.toSet() + "en", locales.toSet())
    }

    @Test
    fun `the manifest points at the supported locales`() {
        val manifest = File(main, "AndroidManifest.xml").readText()

        assertTrue(manifest.contains("android:localeConfig=\"@xml/locales_config\""))
    }

    @Test
    fun `no user-facing text is hard-coded in the app`() {
        // Text, labels, accessibility descriptions and snackbar messages given as literals
        // instead of resources.
        val literal = Regex(
            "(\\bText\\(\\s*|\\btext\\s*=\\s*|contentDescription\\s*=\\s*" +
                    "|\\bshowSnackbar\\(\\s*(message\\s*=\\s*)?)\""
        )
        val offenders = File(main, "java").walkTopDown()
            .filter { it.extension == "kt" }
            .flatMap { file ->
                val source = file.readText()
                literal.findAll(source).map { match ->
                    "${file.name}:${source.substring(0, match.range.first).count { it == '\n' } + 1}"
                }
            }
            .toList()

        assertEquals(emptyList<String>(), offenders)
    }

}
