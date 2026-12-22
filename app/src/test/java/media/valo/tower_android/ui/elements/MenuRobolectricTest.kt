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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DismissibleNavigationDrawer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.lifecycle.ViewModelStore
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material3.rememberDrawerState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import media.valo.tower_android.FakeBillingDataSource
import media.valo.tower_android.FakeCredentialDataSource
import media.valo.tower_android.FakeProfileDataSource
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.FakeTowerDataSource
import media.valo.tower_android.GERMAN
import media.valo.tower_android.TestMessages
import media.valo.tower_android.data.local.preferences.PreferencesManager
import media.valo.tower_android.data.local.preferences.credentials.CredentialRepository
import media.valo.tower_android.data.local.preferences.profile.ProfileRepository
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.local.preferences.settings.SettingsDataSource
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.data.remote.billing.BillingDataSource
import media.valo.tower_android.data.remote.tower.TowerRepository
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TRIAL_DURATION_DAYS
import media.valo.tower_android.text
import media.valo.tower_android.ui.routes.closed.ClosedScreen
import media.valo.tower_android.ui.screens.closed.ClosedScreenViewModel
import media.valo.tower_android.ui.routes.home.HomeScreen
import media.valo.tower_android.ui.routes.pricing.PricingScreen
import media.valo.tower_android.ui.routes.pricing.PricingViewModel
import media.valo.tower_android.ui.routes.vouchers.VoucherViewModel
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import kotlin.time.Duration.Companion.days

//
//  MenuRobolectricTest.kt
//  Tower_Android
//

/**
 * Tests for what the menu says about the user's subscription, and where it leads.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = GERMAN)
class MenuRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val trialStartedAt = System.currentTimeMillis()
    private val billing = FakeBillingDataSource()
    private val settingsRepository = SettingsRepository(FakeSettingsDataSource())
    private val lifecycleOwner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this).apply {
            currentState = Lifecycle.State.RESUMED
        }
    }
    private lateinit var drawerState: DrawerState
    private lateinit var navController: NavHostController
    private val viewModelStore = ViewModelStore()
    private val appScope = CoroutineScope(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        viewModelStore.clear()
        appScope.cancel()
    }

    /**
     * Show the app bar and drawer with real closed and pricing screens in a minimal graph.
     * [start] and [initialDrawer] support opening the menu from a foreground destination.
     */
    @OptIn(ExperimentalMaterial3Api::class)
    private fun showMenu(
        settings: SettingsRepository = settingsRepository,
        start: Any = HomeScreen,
        initialDrawer: DrawerValue = DrawerValue.Open,
        fontScale: Float = 1f,
        billingSource: BillingDataSource = billing
    ) {
        val profileRepository = ProfileRepository(FakeProfileDataSource())
        val viewModel = MenuViewModel(
            preferencesManager = PreferencesManager(
                settingsRepository = settings,
                credentialRepository = CredentialRepository(FakeCredentialDataSource()),
                profileRepository = profileRepository
            ),
            billingRepository = BillingRepository(billingSource)
        )
        val closedViewModel = ClosedScreenViewModel(profileRepository)
        viewModelStore.put("menu", viewModel)
        viewModelStore.put("closed", closedViewModel)
        composeTestRule.setContent {
            navController = rememberNavController()
            drawerState = rememberDrawerState(initialValue = initialDrawer)
            val snackbarHostState = remember { SnackbarHostState() }
            CompositionLocalProvider(
                LocalLifecycleOwner provides lifecycleOwner,
                LocalDensity provides Density(LocalDensity.current.density, fontScale)
            ) {
                DismissibleNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = false,
                    drawerContent = {
                        Menu(
                            viewModel = viewModel,
                            navController = navController,
                            drawerState = drawerState
                        )
                    }
                ) {
                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = {
                            AppBar(drawerState = drawerState, navController = navController)
                        }
                    ) { padding ->
                        NavHost(
                            navController = navController,
                            startDestination = start,
                            modifier = Modifier.padding(padding)
                        ) {
                            composable<HomeScreen> { }
                            composable<PricingScreen> { entry ->
                                val pricing = remember {
                                    PricingViewModel(BillingRepository(billingSource), settings, appScope)
                                        .also { viewModelStore.put("pricing", it) }
                                }
                                val voucher = remember {
                                    VoucherViewModel(TowerRepository(FakeTowerDataSource()))
                                        .also { viewModelStore.put("voucher", it) }
                                }
                                PricingScreen(
                                    isTrialJustStarted = entry.toRoute<PricingScreen>().isTrialJustStarted,
                                    snackbarHostState = snackbarHostState,
                                    modifier = Modifier.fillMaxSize(),
                                    viewModel = pricing,
                                    voucherViewModel = voucher,
                                    onContinue = { navController.popBackStack() }
                                )
                            }
                            composable<ClosedScreen> { entry ->
                                ClosedScreen(
                                    navController = navController,
                                    currentSchedule = entry.toRoute<ClosedScreen>().currentSchedule,
                                    viewModel = closedViewModel
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `closed screen opens pricing through the normal drawer and back returns there`() {
        showMenu(start = ClosedScreen("Montag bis Freitag"), initialDrawer = DrawerValue.Closed)
        composeTestRule.onNodeWithText("Wir haben gerade geschlossen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Abos ansehen").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Menü").performClick()
        composeTestRule.onNodeWithText("Abo").assertIsDisplayed().performClick()
        composeTestRule.runOnIdle {
            assertTrue(navController.currentDestination?.hasRoute<PricingScreen>() == true)
            assertTrue(drawerState.isClosed)
            navController.popBackStack()
        }
        composeTestRule.onNodeWithText("Montag bis Freitag").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Menü").assertIsDisplayed()
        composeTestRule.onNodeWithText("Weiter").assertIsDisplayed()
        composeTestRule.onNodeWithText("Termin vereinbaren").assertIsDisplayed()
    }

    /** Subscription entry stays available without Play billing and replaces the voucher route. */
    @Test
    fun `subscription opens independently of billing without a separate voucher entry`() {
        billing.setState(BillingState(isReady = false, error = TestMessages.offline))
        showMenu()

        composeTestRule.onNodeWithText("Gutschein einlösen").assertDoesNotExist()
        composeTestRule.onNodeWithText("Abo").assertIsDisplayed().performClick()
        composeTestRule.runOnIdle {
            assertTrue(navController.currentDestination?.hasRoute<PricingScreen>() == true)
            assertTrue(drawerState.isClosed)
            navController.popBackStack()
            assertTrue(navController.currentDestination?.hasRoute<HomeScreen>() == true)
            assertEquals(1, billing.refreshCount)
        }
    }

    /** The entire drawer scrolls so its last destination remains reachable with large text. */
    @Test
    @Config(qualifiers = "$GERMAN-w640dp-h240dp-land")
    fun `short landscape drawer scrolls to subscription and back returns home`() {
        showMenu(fontScale = 2f)

        val profile = composeTestRule.onNodeWithText("Theo Test").assertIsDisplayed()
        val initialProfileTop = profile.fetchSemanticsNode().positionInRoot.y
        composeTestRule.onNodeWithText("Abo")
            .performScrollTo().assertIsDisplayed()
        assertTrue(profile.fetchSemanticsNode().positionInRoot.y < initialProfileTop)
        composeTestRule.onNodeWithText("Abo").performClick()
        composeTestRule.runOnIdle {
            assertTrue(navController.currentDestination?.hasRoute<PricingScreen>() == true)
            assertTrue(drawerState.isClosed)
            assertTrue(navController.popBackStack())
            assertTrue(navController.currentDestination?.hasRoute<HomeScreen>() == true)
        }
    }

    /** Content gestures and refresh must never hide the only drawer-opening control. */
    @Test
    fun `app bar stays fixed after scrolling and during successful and failed refresh`() {
        var ready = CompletableDeferred(Unit)
        var refreshes = 0
        val source = object : BillingDataSource by billing {
            override suspend fun refreshPurchases() {
                refreshes++
                ready.await()
                billing.refreshPurchases()
            }
        }
        showMenu(billingSource = source)
        composeTestRule.onNodeWithText("Abo").performClick()
        val menu = composeTestRule.onNodeWithContentDescription("Menü").assertIsDisplayed()
        val initialBounds = menu.fetchSemanticsNode().boundsInRoot
        val scroller = composeTestRule.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
                hasAnyDescendant(hasText("Unsere Abos"))
        )
        scroller.performTouchInput { swipeUp() }
        composeTestRule.onNodeWithText("Unsere Abos").assertIsNotDisplayed()
        assertEquals(initialBounds, menu.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        composeTestRule.onNodeWithContentDescription("Mehr").assertIsDisplayed()
        menu.performClick()
        composeTestRule.onNodeWithText("Startseite").performClick()
        composeTestRule.runOnIdle {
            assertTrue(navController.currentDestination?.hasRoute<HomeScreen>() == true)
            assertTrue(drawerState.isClosed)
        }

        // Returning to pricing still allows pull-to-refresh without moving the app bar.
        menu.performClick()
        composeTestRule.onNodeWithText("Abo").performClick()
        for (error in listOf(null, TestMessages.offline)) {
            composeTestRule.onNodeWithText("Unsere Abos").performScrollTo()
            val before = refreshes
            composeTestRule.runOnIdle {
                ready = CompletableDeferred()
                billing.refreshError = error
            }
            scroller.performTouchInput { swipeDown() }
            composeTestRule.runOnIdle { assertEquals(before + 1, refreshes) }
            assertEquals(initialBounds, menu.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
            menu.performClick()
            composeTestRule.runOnIdle { assertTrue(drawerState.isOpen) }
            composeTestRule.runOnIdle { runBlocking { drawerState.snapTo(DrawerValue.Closed) } }
            composeTestRule.runOnIdle { ready.complete(Unit) }
            assertEquals(initialBounds, menu.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        }
        composeTestRule.onNodeWithText(TestMessages.offline.text()).assertIsDisplayed()
        menu.performClick()
        composeTestRule.onNodeWithText("Startseite").performClick()
        composeTestRule.runOnIdle {
            assertTrue(navController.currentDestination?.hasRoute<HomeScreen>() == true)
        }
    }

    @Test
    fun `offers the subscription without a status before the first call`() {
        showMenu()

        composeTestRule.onNodeWithText("Abo").assertIsDisplayed()
        composeTestRule.onNodeWithText("Testphase").assertDoesNotExist()
    }

    @Test
    fun `shows the trial when the first call writes a start while the menu is open`() {
        showMenu()
        composeTestRule.runOnIdle {
            runBlocking { settingsRepository.startTrialIfNeeded(now = trialStartedAt) }
        }

        composeTestRule.onNodeWithText("Abo").assertIsDisplayed()
        composeTestRule.onNodeWithText("Testphase: $TRIAL_DURATION_DAYS Tage").assertIsDisplayed()
    }

    @Test
    fun `drawer reopening and foreground read fresh trial snapshots`() {
        var startedAt = trialStartedAt
        val settings = object : SettingsDataSource by FakeSettingsDataSource() {
            override val trialStartedAtFlow = flow { emit(startedAt) }
        }
        showMenu(SettingsRepository(settings))
        composeTestRule.onNodeWithText("Testphase: 10 Tage").assertIsDisplayed()

        composeTestRule.runOnIdle {
            runBlocking { drawerState.snapTo(DrawerValue.Closed) }
            startedAt = trialStartedAt - (TRIAL_DURATION_DAYS - 1).days.inWholeMilliseconds
        }
        composeTestRule.runOnIdle {
            runBlocking { drawerState.snapTo(DrawerValue.Open) }
        }
        composeTestRule.onNodeWithText("Testphase: 1 Tag").assertIsDisplayed()

        composeTestRule.runOnIdle {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.CREATED
            startedAt = trialStartedAt - TRIAL_DURATION_DAYS.days.inWholeMilliseconds
        }
        composeTestRule.runOnIdle {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.onNodeWithText("Kostenlos").assertIsDisplayed()
        composeTestRule.onNodeWithText("Testphase", substring = true).assertDoesNotExist()
        assertTrue(billing.refreshCount == 0)
    }

    @Test
    fun `paid ownership overrides trial and survives billing error`() {
        runBlocking { settingsRepository.startTrialIfNeeded(now = trialStartedAt) }
        showMenu()

        composeTestRule.runOnIdle {
            billing.setState(BillingState(ownedTier = SubscriptionTier.BASIC, error = TestMessages.offline))
        }
        composeTestRule.onNodeWithText("Basic").assertIsDisplayed()
        composeTestRule.onNodeWithText("Testphase", substring = true).assertDoesNotExist()
    }

    @Test
    fun `unknown active subscription overrides trial and free badges even during billing errors`() {
        runBlocking { settingsRepository.startTrialIfNeeded(now = 0L) }
        billing.setState(BillingState(hasActiveSubscription = true, isReady = true))
        showMenu()

        composeTestRule.onNodeWithText("Abo aktiv").assertIsDisplayed()
        composeTestRule.onNodeWithText("Testphase", substring = true).assertDoesNotExist()
        composeTestRule.runOnIdle {
            billing.setState(billing.state.value.copy(isReady = false, error = TestMessages.offline))
        }
        composeTestRule.onNodeWithText("Abo aktiv").assertIsDisplayed()
        composeTestRule.onNodeWithText("Kostenlos").assertDoesNotExist()
    }

    @Test
    fun `pending purchase is not described as a paid subscription`() {
        billing.setState(BillingState(hasPendingPurchase = true, isReady = true))
        showMenu()

        composeTestRule.onNodeWithText("Kauf ausstehend").assertIsDisplayed()
        composeTestRule.onNodeWithText("Mini").assertDoesNotExist()
    }

    @Test
    fun `suspended subscription is labeled separately from active and free`() {
        billing.setState(BillingState(hasSuspendedSubscription = true, isReady = true))
        showMenu()

        composeTestRule.onNodeWithText("Abo ausgesetzt").assertIsDisplayed()
        composeTestRule.onNodeWithText("Kostenlos").assertDoesNotExist()
        composeTestRule.onNodeWithText("Mini").assertDoesNotExist()
    }

    @Test
    fun `trial storage failure does not break menu or paid badge`() {
        val settings = object : SettingsDataSource by FakeSettingsDataSource() {
            override val trialStartedAtFlow: Flow<Long?> = flow {
                throw IOException("Storage unavailable")
            }
        }
        billing.setState(BillingState(ownedTier = SubscriptionTier.POWER, isReady = true))
        showMenu(SettingsRepository(settings))

        composeTestRule.onNodeWithText("Power").assertIsDisplayed()
        composeTestRule.onNodeWithText("Abo").performClick()
        composeTestRule.waitForIdle()
        assertTrue(navController.currentDestination?.hasRoute<PricingScreen>() == true)
    }

    @Test
    fun `opens the pricing when the subscription is tapped`() {
        showMenu()

        composeTestRule.onNodeWithText("Abo").performClick()
        composeTestRule.waitForIdle()

        assertTrue(navController.currentDestination?.hasRoute<PricingScreen>() == true)
        // Only the first call gets to announce the trial, not the menu.
        val route = navController.currentBackStackEntry?.toRoute<PricingScreen>()
        assertFalse(route?.isTrialJustStarted == true)
    }

}
