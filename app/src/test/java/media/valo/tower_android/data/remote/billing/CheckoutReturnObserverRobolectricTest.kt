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

package media.valo.tower_android.data.remote.billing

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.android.billingclient.api.ProxyBillingActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
class CheckoutReturnObserverRobolectricTest {
    private lateinit var host: Activity
    private lateinit var application: Application
    private lateinit var originalCallbacks: List<Application.ActivityLifecycleCallbacks>
    private lateinit var observerCallback: Application.ActivityLifecycleCallbacks
    private lateinit var dispose: () -> Unit
    private var returns = 0

    @Before
    fun observeCheckout() {
        host = Robolectric.buildActivity(Activity::class.java).get()
        application = host.application
        originalCallbacks = registeredCallbacks()
        dispose = AndroidCheckoutReturnObserver().observe(host) {
            returns++
            // Unregister before calling application code, not only after it returns.
            assertEquals(originalCallbacks, registeredCallbacks())
        }
        observerCallback = (registeredCallbacks() - originalCallbacks.toSet()).single()
    }

    @After
    fun stopObserving() {
        dispose()
    }

    @Test
    fun `billing proxy has a public empty constructor and attaches without launching Play`() {
        assertNotNull(ProxyBillingActivity::class.java.getConstructor())

        val checkout = checkoutActivity()

        assertSame(application, checkout.application)
        assertFalse(checkout.isFinishing)
        assertFalse(checkout.isChangingConfigurations)
        assertNull(shadowOf(checkout).lastIntentSenderRequest)
        assertTrue(shadowOf(application).boundServiceConnections.isEmpty())
        assertEquals(0, returns)
    }

    @Test
    fun `created checkout finishing destruction returns once and unregisters`() {
        val checkout = checkoutActivity()
        dispatch { onActivityCreated(checkout, null) }
        assertWaiting()

        checkout.finish()
        assertTrue(checkout.isFinishing)
        assertEquals(0, returns)
        dispatch { onActivityDestroyed(checkout) }

        assertEquals(1, returns)
        assertEquals(originalCallbacks, registeredCallbacks())
        dispatch { onActivityDestroyed(checkout) }
        // An already captured lifecycle dispatch must also be fenced after completion.
        observerCallback.onActivityDestroyed(checkout)
        dispose()
        dispose()
        assertEquals(1, returns)
        assertEquals(originalCallbacks, registeredCallbacks())
    }

    @Test
    fun `finishing destruction without an observed checkout creation is ignored`() {
        val unseenCheckout = checkoutActivity()
        unseenCheckout.finish()

        dispatch { onActivityDestroyed(unseenCheckout) }

        assertWaiting()
        completeNewCheckout()
        assertEquals(1, returns)
    }

    @Test
    fun `older checkout destruction cannot complete the currently observed proxy`() {
        val olderCheckout = checkoutActivity()
        val checkout = checkoutActivity()
        dispatch { onActivityCreated(checkout, null) }
        olderCheckout.finish()
        dispatch { onActivityDestroyed(olderCheckout) }
        assertWaiting()
        checkout.finish()
        dispatch { onActivityDestroyed(checkout) }
        assertEquals(1, returns)
    }

    @Test
    fun `non-finishing checkout destruction keeps observation registered`() {
        val checkout = checkoutActivity()
        dispatch { onActivityCreated(checkout, null) }
        assertFalse(checkout.isFinishing)
        assertFalse(checkout.isChangingConfigurations)

        dispatch { onActivityDestroyed(checkout) }

        assertWaiting()
        completeNewCheckout()
        assertEquals(1, returns)
    }

    @Test
    fun `configuration recreation keeps monitoring until the replacement checkout finishes`() {
        val checkout = checkoutActivity()
        val savedState = Bundle()
        dispatch { onActivityCreated(checkout, null) }
        dispatch { onActivitySaveInstanceState(checkout, savedState) }
        ReflectionHelpers.setField(checkout, "mChangingConfigurations", true)
        assertTrue(checkout.isChangingConfigurations)
        assertFalse(checkout.isFinishing)

        dispatch { onActivityDestroyed(checkout) }
        ReflectionHelpers.setField(host, "mChangingConfigurations", true)
        dispatch { onActivityDestroyed(host) }
        val replacementHost = Robolectric.buildActivity(Activity::class.java).get()
        dispatch { onActivityCreated(replacementHost, savedState) }
        dispatch { onActivityStarted(replacementHost) }
        dispatch { onActivityResumed(replacementHost) }
        assertWaiting()

        val replacementCheckout = checkoutActivity()
        dispatch { onActivityCreated(replacementCheckout, savedState) }
        assertWaiting()
        replacementCheckout.finish()
        dispatch { onActivityDestroyed(replacementCheckout) }

        assertEquals(1, returns)
        assertEquals(originalCallbacks, registeredCallbacks())
    }

    @Test
    fun `configuration destruction is ignored even when finishing is also set`() {
        val checkout = checkoutActivity()
        dispatch { onActivityCreated(checkout, null) }
        ReflectionHelpers.setField(checkout, "mChangingConfigurations", true)
        checkout.finish()
        assertTrue(checkout.isChangingConfigurations)
        assertTrue(checkout.isFinishing)

        dispatch { onActivityDestroyed(checkout) }

        assertWaiting()
        completeNewCheckout()
        assertEquals(1, returns)
    }

    @Test
    fun `host resume without stop does not complete checkout`() {
        dispatch { onActivityResumed(host) }
        assertWaiting()
        val checkout = checkoutActivity()
        dispatch { onActivityCreated(checkout, null) }

        dispatch { onActivityPaused(host) }
        dispatch { onActivityResumed(host) }
        dispatch { onActivityResumed(host) }

        assertWaiting()
        checkout.finish()
        dispatch { onActivityDestroyed(checkout) }
        assertEquals(1, returns)
    }

    @Test
    fun `host stop and resume and unrelated finishing destruction are not checkout return`() {
        val checkout = checkoutActivity()
        dispatch { onActivityCreated(checkout, null) }
        dispatch { onActivityPaused(host) }
        dispatch { onActivityStopped(host) }
        dispatch { onActivityStarted(host) }
        dispatch { onActivityResumed(host) }
        assertWaiting()

        val unrelated = Robolectric.buildActivity(Activity::class.java).get()
        dispatch { onActivityCreated(unrelated, null) }
        unrelated.finish()
        dispatch { onActivityDestroyed(unrelated) }
        host.finish()
        dispatch { onActivityDestroyed(host) }

        assertWaiting()
        checkout.finish()
        dispatch { onActivityDestroyed(checkout) }
        assertEquals(1, returns)
    }

    @Test
    fun `disposing after checkout creation unregisters and ignores late destruction`() {
        val checkout = checkoutActivity()
        dispatch { onActivityCreated(checkout, null) }

        dispose()
        dispose()

        assertEquals(originalCallbacks, registeredCallbacks())
        checkout.finish()
        dispatch { onActivityDestroyed(checkout) }
        observerCallback.onActivityDestroyed(checkout)
        assertEquals(0, returns)
        assertEquals(originalCallbacks, registeredCallbacks())
    }

    @Test
    fun `disposing before checkout creation ignores subsequent checkout events`() {
        dispose()
        assertEquals(originalCallbacks, registeredCallbacks())
        val checkout = checkoutActivity()

        dispatch { onActivityCreated(checkout, null) }
        checkout.finish()
        dispatch { onActivityDestroyed(checkout) }
        observerCallback.onActivityCreated(checkout, null)
        observerCallback.onActivityDestroyed(checkout)

        assertEquals(0, returns)
        assertEquals(originalCallbacks, registeredCallbacks())
    }

    private fun assertWaiting() {
        assertEquals(0, returns)
        assertTrue(registeredCallbacks().contains(observerCallback))
    }

    private fun completeNewCheckout() {
        val checkout = checkoutActivity()
        dispatch { onActivityCreated(checkout, null) }
        checkout.finish()
        dispatch { onActivityDestroyed(checkout) }
    }

    // Billing 9.1.0's onActivityResult calls finish(), and onDestroy checks isFinishing.
    // buildActivity attaches the real public SDK type without calling onCreate.
    // Never call create/setup here: onCreate launches Play's pending intent and registers receivers.
    private fun checkoutActivity(): ProxyBillingActivity =
        Robolectric.buildActivity(ProxyBillingActivity::class.java).get()

    // Dispatch snapshots of the application's actual registrations, as Android does.
    // This exercises registration/removal without invoking Billing's own lifecycle methods.
    private fun dispatch(event: Application.ActivityLifecycleCallbacks.() -> Unit) {
        registeredCallbacks().forEach(event)
    }

    private fun registeredCallbacks(): List<Application.ActivityLifecycleCallbacks> =
        ReflectionHelpers.getField<List<Application.ActivityLifecycleCallbacks>>(
            application,
            "mActivityLifecycleCallbacks",
        ).toList()
}
