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

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import media.valo.tower_android.FakeBillingDataSource
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.FakeTowerDataSource
import media.valo.tower_android.GERMAN
import media.valo.tower_android.TestMessages
import media.valo.tower_android.data.local.preferences.settings.SettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.data.remote.tower.TowerRepository
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.ui.routes.call.CallScreen
import media.valo.tower_android.ui.routes.closed.ClosedScreen
import media.valo.tower_android.ui.routes.home.HomeScreen
import media.valo.tower_android.ui.routes.loading.LoadingScreen
import media.valo.tower_android.ui.routes.login.LoginScreen
import media.valo.tower_android.ui.routes.news.NewsScreen
import media.valo.tower_android.ui.routes.outdated.OutdatedAppVersionScreen
import media.valo.tower_android.ui.routes.pricing.PricingScreen
import media.valo.tower_android.ui.routes.pricing.PricingViewModel
import media.valo.tower_android.ui.routes.vouchers.VoucherViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = GERMAN)
class TrialExpiryNavigationRobolectricTest {
    @get:Rule
    val compose = createComposeRule()
    private lateinit var navController: NavHostController
    private val appScope = CoroutineScope(Dispatchers.Unconfined)
    private val store = ViewModelStore()
    private val settings = FakeSettingsDataSource(trialStartedAt = 0L)
    private val billing = FakeBillingDataSource(
        offers = listOf(SubscriptionOffer(SubscriptionTier.MINI, "Mini", "", "9,99 €"))
    )
    private val lifecycleOwner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this).apply {
            currentState = Lifecycle.State.RESUMED
        }
    }

    @After
    fun tearDown() {
        store.clear()
        appScope.cancel()
    }

    private fun show(start: Any = HomeScreen, dataSource: SettingsDataSource = settings) {
        val repository = SettingsRepository(dataSource)
        val billingRepository = BillingRepository(billing)
        val vm = TrialExpiryViewModel(repository, billingRepository, appScope)
        store.put("expiry", vm)
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                navController = rememberNavController()
                NavHost(navController, startDestination = start) {
                    composable<HomeScreen> { HomeScreen(navController, Modifier.fillMaxSize()) }
                    composable<CallScreen> { }
                    composable<PricingScreen> { entry ->
                        val pricing = remember {
                            PricingViewModel(billingRepository, repository, appScope)
                                .also { store.put("pricing", it) }
                        }
                        PricingScreen(
                            isTrialJustStarted = entry.toRoute<PricingScreen>().isTrialJustStarted,
                            snackbarHostState = remember { SnackbarHostState() },
                            modifier = Modifier.fillMaxSize(),
                            viewModel = pricing,
                            voucherViewModel = remember {
                                VoucherViewModel(TowerRepository(FakeTowerDataSource()))
                                    .also { store.put("voucher", it) }
                            },
                            onContinue = { navController.popBackStack() }
                        )
                    }
                    composable<LoadingScreen> { }
                    composable<LoginScreen> { }
                    composable<OutdatedAppVersionScreen> { }
                    composable<ClosedScreen> { }
                    composable<NewsScreen> { }
                }
                TrialExpiryNavigation(navController, vm)
            }
        }
        compose.waitForIdle()
    }

    private fun goBack() {
        compose.runOnUiThread { navController.popBackStack() }
        compose.waitForIdle()
    }

    @Test
    fun `expiry opens pricing directly with a working purchase action`() {
        show()
        assertFalse(navController.currentBackStackEntry!!.toRoute<PricingScreen>().isTrialJustStarted)
        compose.onNodeWithText("Deine kostenlose Testphase ist beendet.").assertIsDisplayed()
        compose.onNodeWithText("Mini abonnieren").performScrollTo().assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(listOf(SubscriptionTier.MINI), billing.launchedTiers)
    }

    @Test
    fun `free choice returns home and immediately permits calling`() {
        show()
        compose.onNodeWithText("Kostenlos weiter nutzen").performClick()
        compose.onNodeWithText("Unsere Abos").assertDoesNotExist()
        compose.onNodeWithContentDescription("Jetzt anrufen").performClick()
        compose.waitForIdle()
        assertTrue(navController.currentDestination?.hasRoute<CallScreen>() == true)
    }

    @Test
    fun `back returns home without reopening pricing`() = runBlocking {
        show()
        goBack()
        compose.onNodeWithContentDescription("Jetzt anrufen").assertIsDisplayed()
        assertTrue(settings.trialExpiryNoticeSeenFlow.first() == true)
    }

    @Test
    fun `back returns home after purchase using standard navigation`() {
        show()
        compose.runOnIdle {
            billing.setState(BillingState(ownedTier = SubscriptionTier.MINI, isReady = true))
        }
        compose.onNodeWithText("Dein Abo Mini ist aktiv.").assertIsDisplayed()
        compose.onNodeWithText("Zurück").assertDoesNotExist()

        goBack()

        assertTrue(navController.currentDestination?.hasRoute<HomeScreen>() == true)
        assertEquals(SubscriptionTier.MINI, billing.state.value.ownedTier)
    }

    @Test
    fun `back from expiry pricing preserves the news destination`() {
        show(NewsScreen)
        assertTrue(navController.currentDestination?.hasRoute<PricingScreen>() == true)
        goBack()
        assertTrue(navController.currentDestination?.hasRoute<NewsScreen>() == true)
    }

    @Test
    fun `back from expiry pricing preserves the closed destination`() {
        show(ClosedScreen("Geschlossen"))
        assertTrue(navController.currentDestination?.hasRoute<PricingScreen>() == true)
        goBack()
        assertTrue(navController.currentDestination?.hasRoute<ClosedScreen>() == true)
    }

    @Test
    fun `drawer navigation also dismisses the expiry presentation`() {
        show()
        compose.runOnUiThread { navController.navigate(NewsScreen) }
        compose.waitForIdle()
        assertTrue(navController.currentDestination?.hasRoute<NewsScreen>() == true)
    }

    @Test
    fun `failed persistence does not reopen pricing after back`() {
        val unwritable = object : SettingsDataSource by settings {
            override suspend fun setTrialExpiryNoticeSeen(seen: Boolean?) {
                throw IOException("Unavailable")
            }
        }
        show(dataSource = unwritable)
        goBack()
        assertTrue(navController.currentDestination?.hasRoute<HomeScreen>() == true)
    }

    @Test
    fun `calls and required startup routes never open expiry pricing`() = runBlocking {
        show(CallScreen)
        assertTrue(navController.currentDestination?.hasRoute<CallScreen>() == true)
        for (route in listOf(LoadingScreen, LoginScreen, OutdatedAppVersionScreen)) {
            compose.runOnUiThread { navController.navigate(route) }
            compose.waitForIdle()
            assertFalse(navController.currentDestination.canShowTrialExpiryNotice())
            compose.onNodeWithText("Unsere Abos").assertDoesNotExist()
        }
        assertFalse(settings.trialExpiryNoticeSeenFlow.first() == true)
    }

    @Test
    fun `existing pricing is not duplicated or marked as an expiry presentation`() = runBlocking {
        show(PricingScreen())
        assertTrue(navController.currentDestination?.hasRoute<PricingScreen>() == true)
        assertFalse(settings.trialExpiryNoticeSeenFlow.first() == true)
    }

    @Test
    fun `foreground recollects trial snapshot and presents expiry only when resumed`() {
        var startedAt = System.currentTimeMillis()
        val snapshots = object : SettingsDataSource by settings {
            override val trialStartedAtFlow = flow {
                emit(startedAt)
                awaitCancellation()
            }
        }
        show(dataSource = snapshots)
        assertTrue(navController.currentDestination?.hasRoute<HomeScreen>() == true)
        compose.runOnUiThread {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.STARTED
            startedAt = 0L
        }
        compose.waitForIdle()
        assertTrue(navController.currentDestination?.hasRoute<HomeScreen>() == true)
        compose.runOnUiThread { lifecycleOwner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.waitForIdle()
        assertTrue(navController.currentDestination?.hasRoute<PricingScreen>() == true)
    }

    @Test
    fun `offline billing leaves call action available`() {
        billing.refreshError = TestMessages.offline
        show()
        compose.onNodeWithContentDescription("Jetzt anrufen").performClick()
        compose.waitForIdle()
        assertTrue(navController.currentDestination?.hasRoute<CallScreen>() == true)
    }

    @Test
    fun `paid users can call without expiry pricing`() {
        billing.setState(BillingState(ownedTier = SubscriptionTier.MINI, isReady = true))
        show()
        compose.onNodeWithContentDescription("Jetzt anrufen").performClick()
        compose.waitForIdle()
        assertTrue(navController.currentDestination?.hasRoute<CallScreen>() == true)
    }
}
