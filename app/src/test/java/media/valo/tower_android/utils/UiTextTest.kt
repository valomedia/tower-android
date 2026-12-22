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

package media.valo.tower_android.utils

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import media.valo.tower_android.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

//
//  UiTextTest.kt
//  Tower_Android
//

/**
 * Tests for [UiText] resolving a resource in the language in effect when it is presented.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UiTextTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** The application context's resources, but for [locale]. */
    private fun contextFor(locale: Locale): Context =
        context.createConfigurationContext(Configuration().apply { setLocale(locale) })

    @Test
    fun `one message is shown in the language of the context it is resolved with`() {
        val message = UiText.string(R.string.billing_error_already_owned)

        assertEquals(
            "A subscription already exists. Please manage it in Google Play.",
            message.asString(contextFor(Locale.ENGLISH))
        )
        assertEquals(
            "Es besteht bereits ein Abonnement. Bitte verwalte es bei Google Play.",
            message.asString(contextFor(Locale.GERMAN))
        )
    }

    @Test
    fun `unsupported languages fall back to the English default`() {
        val message = UiText.string(R.string.call_state_connected)

        assertEquals("Connected", message.asString(contextFor(Locale.FRENCH)))
        assertEquals("Connected", message.asString(contextFor(Locale.JAPANESE)))
    }

    @Test
    fun `formats arguments into the resource instead of concatenating them`() {
        val message = UiText.string(R.string.tier_subscribe, "Mini")

        assertEquals("Subscribe to Mini", message.asString(contextFor(Locale.ENGLISH)))
        assertEquals("Mini abonnieren", message.asString(contextFor(Locale.GERMAN)))
        assertEquals(
            "Valid until: 31/01/2030, 12:00",
            UiText.string(R.string.voucher_valid_until, "31/01/2030", "12:00")
                .asString(contextFor(Locale.ENGLISH))
        )
        assertEquals(
            "Gültig bis: 31.01.2030, 12:00",
            UiText.string(R.string.voucher_valid_until, "31.01.2030", "12:00")
                .asString(contextFor(Locale.GERMAN))
        )
    }

    @Test
    fun `selects the plural form by quantity and formats the quantity`() {
        fun minutes(count: Int) = UiText.plural(R.plurals.tier_minutes_per_month, count, count)

        assertEquals("1 minute per month", minutes(1).asString(contextFor(Locale.ENGLISH)))
        assertEquals("20 minutes per month", minutes(20).asString(contextFor(Locale.ENGLISH)))
        assertEquals("1 Minute pro Monat", minutes(1).asString(contextFor(Locale.GERMAN)))
        assertEquals("20 Minuten pro Monat", minutes(20).asString(contextFor(Locale.GERMAN)))
    }

    @Test
    fun `resolves message arguments before formatting them`() {
        val message = UiText.string(R.string.pricing_active_tier, UiText.string(R.string.badge_free))

        assertEquals("Your Free subscription is active.", message.asString(contextFor(Locale.ENGLISH)))
        assertEquals("Dein Abo Kostenlos ist aktiv.", message.asString(contextFor(Locale.GERMAN)))
    }

    @Test
    fun `messages are equal when they name the same resource and arguments`() {
        assertEquals(
            UiText.string(R.string.billing_error_wait),
            UiText.string(R.string.billing_error_wait)
        )
        assertEquals(
            UiText.string(R.string.tier_subscribe, "Mini"),
            UiText.string(R.string.tier_subscribe, "Mini")
        )
        assertEquals(
            UiText.string(R.string.tier_subscribe, "Mini").hashCode(),
            UiText.string(R.string.tier_subscribe, "Mini").hashCode()
        )
        assertNotEquals(
            UiText.string(R.string.billing_error_wait),
            UiText.string(R.string.billing_error_pending)
        )
        assertNotEquals(
            UiText.string(R.string.tier_subscribe, "Mini"),
            UiText.string(R.string.tier_subscribe, "Basic")
        )
        assertEquals(
            UiText.plural(R.plurals.badge_trial_days, 3, 3),
            UiText.plural(R.plurals.badge_trial_days, 3, 3)
        )
        assertNotEquals(
            UiText.plural(R.plurals.badge_trial_days, 3, 3),
            UiText.plural(R.plurals.badge_trial_days, 4, 4)
        )
        // A string and a plural of the same name and quantity are different messages.
        assertNotEquals(
            UiText.string(R.string.badge_free),
            UiText.plural(R.plurals.badge_trial_days, 1, 1)
        )
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun `resolves with the configured locale of the application context`() {
        assertEquals(
            "Abo aktiv",
            UiText.string(R.string.badge_subscription_active).asString(context)
        )
    }

}
