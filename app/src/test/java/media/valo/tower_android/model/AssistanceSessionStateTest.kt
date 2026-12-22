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
import androidx.test.core.app.ApplicationProvider
import media.valo.tower_android.R
import media.valo.tower_android.utils.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

//
//  AssistanceSessionStateTest.kt
//  Tower_Android
//
//  Created by:
//      * Yatsar (Agent)
//

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AssistanceSessionStateTest {

    private fun UiText.text(): String = asString(ApplicationProvider.getApplicationContext())

    @Test
    fun `uses waiting message while queue position is unknown`() {
        assertEquals(
            UiText.string(R.string.call_state_waiting),
            AssistanceSessionState.WAITING.toDisplayText(null)
        )
    }

    @Test
    fun `uses next in line message for queue position zero`() {
        assertEquals(
            UiText.string(R.string.call_queue_next),
            AssistanceSessionState.WAITING.toDisplayText(0)
        )
    }

    @Test
    fun `uses plural queue message for one person ahead`() {
        assertEquals(
            UiText.plural(R.plurals.call_queue_ahead, 1, 1),
            AssistanceSessionState.WAITING.toDisplayText(1)
        )
    }

    @Test
    fun `uses plural queue message for multiple people ahead`() {
        assertEquals(
            UiText.plural(R.plurals.call_queue_ahead, 3, 3),
            AssistanceSessionState.WAITING.toDisplayText(3)
        )
    }

    @Test
    fun `ignores queue position outside waiting state`() {
        assertEquals(
            UiText.string(R.string.call_state_connecting),
            AssistanceSessionState.CONNECTING.toDisplayText(3)
        )
    }

    @Test
    fun `non-waiting status does not keep queue position`() {
        val status = AssistanceSessionStatus.of(AssistanceSessionState.CONNECTING)

        assertEquals(AssistanceSessionState.CONNECTING, status.state)
        assertNull(status.queuePosition)
        assertEquals(UiText.string(R.string.call_state_connecting), status.displayText)
    }

    @Test
    fun `waiting status keeps queue position with state`() {
        val status = AssistanceSessionStatus.waiting(2)

        assertEquals(AssistanceSessionState.WAITING, status.state)
        assertEquals(2, status.queuePosition)
        assertEquals(UiText.plural(R.plurals.call_queue_ahead, 2, 2), status.displayText)
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun `describes every state and queue position in English`() {
        assertEquals(
            listOf("Connecting…", "Waiting for assistance…", "Setting up call…", "Connected", "Disconnected"),
            AssistanceSessionState.entries.map { it.label.text() }
        )
        assertEquals("We’ll be with you shortly", AssistanceSessionStatus.waiting(0).displayText.text())
        assertEquals("One person ahead of you", AssistanceSessionStatus.waiting(1).displayText.text())
        assertEquals("3 people ahead of you", AssistanceSessionStatus.waiting(3).displayText.text())
        assertEquals("Waiting for assistance…", AssistanceSessionStatus.waiting().displayText.text())
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun `describes every state and queue position in German`() {
        assertEquals(
            listOf(
                "Verbindung herstellen…", "Warten auf Assistenz…", "Anrufaufbau…", "Verbunden",
                "Verbindung getrennt"
            ),
            AssistanceSessionState.entries.map { it.label.text() }
        )
        assertEquals("Wir sind gleich für dich da", AssistanceSessionStatus.waiting(0).displayText.text())
        assertEquals("Eine Person vor dir", AssistanceSessionStatus.waiting(1).displayText.text())
        assertEquals("3 Personen vor dir", AssistanceSessionStatus.waiting(3).displayText.text())
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun `does not localize the names of the states`() {
        assertEquals(
            listOf("INITIALIZING", "WAITING", "CONNECTING", "CONNECTED", "DISCONNECTED"),
            AssistanceSessionState.entries.map { it.name }
        )
        assertEquals("WAITING", AssistanceSessionState.WAITING.toString())
    }

}
