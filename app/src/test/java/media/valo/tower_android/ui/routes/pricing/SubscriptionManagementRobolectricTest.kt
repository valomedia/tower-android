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

package media.valo.tower_android.ui.routes.pricing

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import media.valo.tower_android.model.SubscriptionTier

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SubscriptionManagementRobolectricTest {
    @Test
    fun `management opens Google Play for the exact package and owned product`() {
        var launched: Intent? = null
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: Intent) { launched = intent }
        }

        assertTrue(openSubscriptionManagement(context, SubscriptionTier.BASIC))
        assertEquals(Intent.ACTION_VIEW, launched?.action)
        assertEquals("https", launched?.data?.scheme)
        assertEquals("play.google.com", launched?.data?.host)
        assertEquals("/store/account/subscriptions", launched?.data?.path)
        assertEquals("media.valo.tower_android", launched?.data?.getQueryParameter("package"))
        assertEquals(SubscriptionTier.BASIC.productId, launched?.data?.getQueryParameter("sku"))
    }

    @Test
    fun `suspended ownership without an active tier opens the subscription list`() {
        var launched: Intent? = null
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: Intent) { launched = intent }
        }

        assertTrue(openSubscriptionManagement(context, null))
        assertEquals(Intent.ACTION_VIEW, launched?.action)
        assertEquals("https://play.google.com/store/account/subscriptions", launched?.data.toString())
    }

    @Test
    fun `missing link handler returns failure instead of crashing`() {
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: Intent) { throw ActivityNotFoundException() }
        }
        assertFalse(openSubscriptionManagement(context, SubscriptionTier.MINI))
    }

    @Test
    fun `restricted link handler returns failure instead of crashing`() {
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: Intent) { throw SecurityException() }
        }
        assertFalse(openSubscriptionManagement(context, SubscriptionTier.POWER))
    }
}
