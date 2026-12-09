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

package media.valo.tower_android.ui.elements

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import media.valo.tower_android.FakeBillingDataSource
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.ui.TrialExpiryViewModel
import media.valo.tower_android.ui.routes.call.CallScreen
import media.valo.tower_android.ui.routes.closed.ClosedScreen
import media.valo.tower_android.ui.routes.home.HomeScreen
import media.valo.tower_android.ui.routes.loading.LoadingScreen
import media.valo.tower_android.ui.routes.login.LoginScreen
import media.valo.tower_android.ui.routes.news.NewsScreen
import media.valo.tower_android.ui.routes.outdated.OutdatedAppVersionScreen
import media.valo.tower_android.ui.routes.pricing.PricingScreen
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TrialExpiryReminderRobolectricTest {
    @get:Rule
    val compose = createComposeRule()
    private lateinit var navController: NavHostController
    private val appScope = CoroutineScope(Dispatchers.Unconfined)
    private val store = ViewModelStore()
    private val billing = FakeBillingDataSource()

    @After
    fun tearDown() {
        store.clear()
        appScope.cancel()
    }

    private fun show(start: Any = HomeScreen) {
        val vm = TrialExpiryViewModel(
            SettingsRepository(FakeSettingsDataSource(isFreshInstall = false)),
            BillingRepository(billing), appScope
        )
        store.put("expiry", vm)
        compose.setContent {
            navController = rememberNavController()
            NavHost(navController, startDestination = start) {
                composable<HomeScreen> { HomeScreen(navController, Modifier.fillMaxSize()) }
                composable<CallScreen> { }
                composable<PricingScreen> { }
                composable<LoadingScreen> { }
                composable<LoginScreen> { }
                composable<OutdatedAppVersionScreen> { }
                composable<ClosedScreen> { }
                composable<NewsScreen> { }
            }
            TrialExpiryReminder(navController, vm)
        }
        compose.waitForIdle()
    }

    @Test
    fun `free choice closes reminder and immediately permits calling`() {
        show()
        compose.onNodeWithText("Deine Testphase ist vorbei").assertIsDisplayed()
        compose.onNodeWithText("Kostenlos weiternutzen").performClick()
        compose.onNodeWithText("Deine Testphase ist vorbei").assertDoesNotExist()
        compose.onNodeWithContentDescription("Jetzt anrufen").performClick()
        compose.waitForIdle()
        assertTrue(navController.currentDestination?.hasRoute<CallScreen>() == true)
    }

    @Test
    fun `offers open normal pricing and back returns home without another popup`() {
        show()
        compose.onNodeWithText("Abos ansehen").performClick()
        compose.waitForIdle()
        assertFalse(navController.currentBackStackEntry!!.toRoute<PricingScreen>().isTrialJustStarted)
        compose.runOnUiThread { navController.popBackStack() }
        compose.waitForIdle()
        compose.onNodeWithText("Deine Testphase ist vorbei").assertDoesNotExist()
        compose.onNodeWithContentDescription("Jetzt anrufen").assertIsDisplayed()
    }

    @Test
    fun `calls and required startup routes never display expiry dialog`() {
        show(CallScreen)
        val excluded = listOf(CallScreen, LoadingScreen, LoginScreen, OutdatedAppVersionScreen, PricingScreen())
        for (route in excluded) {
            compose.runOnUiThread { navController.navigate(route) }
            compose.waitForIdle()
            assertFalse(navController.currentDestination.canShowTrialExpiryNotice())
            compose.onNodeWithText("Deine Testphase ist vorbei").assertDoesNotExist()
        }
    }

    @Test
    fun `home news and closed routes allow the optional reminder`() {
        show()
        for (route in listOf(HomeScreen, NewsScreen, ClosedScreen("Geschlossen"))) {
            compose.runOnUiThread { navController.navigate(route) }
            compose.waitForIdle()
            assertTrue(navController.currentDestination.canShowTrialExpiryNotice())
            compose.onNodeWithText("Deine Testphase ist vorbei").assertIsDisplayed()
        }
    }

    @Test
    fun `offline billing leaves call action available`() {
        billing.refreshError = "Offline"
        show()
        compose.onNodeWithText("Deine Testphase ist vorbei").assertDoesNotExist()
        compose.onNodeWithContentDescription("Jetzt anrufen").performClick()
        compose.waitForIdle()
        assertTrue(navController.currentDestination?.hasRoute<CallScreen>() == true)
    }

    @Test
    fun `paid users can call without the expiry reminder`() {
        billing.setState(BillingState(ownedTier = SubscriptionTier.MINI, isReady = true))
        show()
        compose.onNodeWithText("Deine Testphase ist vorbei").assertDoesNotExist()
        compose.onNodeWithContentDescription("Jetzt anrufen").performClick()
        compose.waitForIdle()
        assertTrue(navController.currentDestination?.hasRoute<CallScreen>() == true)
    }
}
