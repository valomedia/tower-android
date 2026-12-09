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
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import media.valo.tower_android.FakeBillingDataSource
import media.valo.tower_android.FakeCredentialDataSource
import media.valo.tower_android.FakeProfileDataSource
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.data.local.preferences.PreferencesManager
import media.valo.tower_android.data.local.preferences.credentials.CredentialRepository
import media.valo.tower_android.data.local.preferences.profile.ProfileRepository
import media.valo.tower_android.data.local.preferences.settings.FakeTrialClock
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.local.preferences.settings.SettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.TrialRecord
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TRIAL_DAY_MILLIS
import media.valo.tower_android.model.TRIAL_DURATION_DAYS
import media.valo.tower_android.ui.routes.home.HomeScreen
import media.valo.tower_android.ui.routes.pricing.PricingScreen
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

//
//  MenuRobolectricTest.kt
//  Tower_Android
//

/**
 * When the trial behind the menu started, in epoch milliseconds.
 */
private const val TRIAL_STARTED_AT = 1_700_000_000_000L

/**
 * Tests for what the menu says about the user's subscription, and where it leads.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MenuRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /**
     * The settings behind the menu, with no call made yet.
     */
    private val clock = FakeTrialClock(TRIAL_STARTED_AT)
    private val billing = FakeBillingDataSource()
    private val settingsRepository = SettingsRepository(FakeSettingsDataSource(), clock)

    private lateinit var navController: NavHostController

    /**
     * Show the menu against the settings, next to a graph of empty destinations for it to
     * navigate.
     */
    private fun showMenu(settings: SettingsRepository = settingsRepository) {
        val viewModel = MenuViewModel(
            preferencesManager = PreferencesManager(
                settingsRepository = settings,
                credentialRepository = CredentialRepository(FakeCredentialDataSource()),
                profileRepository = ProfileRepository(FakeProfileDataSource())
            ),
            billingRepository = BillingRepository(billing)
        )
        composeTestRule.setContent {
            navController = rememberNavController()

            NavHost(navController = navController, startDestination = HomeScreen) {
                composable<HomeScreen> { }
                composable<PricingScreen> { }
            }
            Menu(
                viewModel = viewModel,
                navController = navController,
                drawerState = rememberDrawerState(initialValue = DrawerValue.Open)
            )
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `offers the subscription without a status before the first call`() {
        showMenu()

        composeTestRule.onNodeWithText("Abo").assertIsDisplayed()
        composeTestRule.onNodeWithText("Testphase").assertDoesNotExist()
    }

    @Test
    fun `shows the user on the trial once their first call has started it`() {
        runBlocking { settingsRepository.startTrialIfNeeded(now = TRIAL_STARTED_AT) }

        showMenu()

        composeTestRule.onNodeWithText("Abo").assertIsDisplayed()
        composeTestRule.onNodeWithText("Testphase: $TRIAL_DURATION_DAYS Tage").assertIsDisplayed()
    }

    @Test
    fun `updates remaining days and replaces expired trial with free badge`() {
        runBlocking { settingsRepository.startTrialIfNeeded(now = TRIAL_STARTED_AT) }
        showMenu()

        composeTestRule.runOnIdle {
            clock.advanceTo(TRIAL_STARTED_AT + (TRIAL_DURATION_DAYS - 1) * TRIAL_DAY_MILLIS)
        }
        composeTestRule.onNodeWithText("Testphase: 1 Tag").assertIsDisplayed()

        composeTestRule.runOnIdle {
            clock.advanceTo(TRIAL_STARTED_AT + TRIAL_DURATION_DAYS * TRIAL_DAY_MILLIS)
        }
        composeTestRule.onNodeWithText("Kostenlos").assertIsDisplayed()
        composeTestRule.onNodeWithText("Testphase", substring = true).assertDoesNotExist()
    }

    @Test
    fun `paid ownership overrides trial and survives billing error`() {
        runBlocking { settingsRepository.startTrialIfNeeded(now = TRIAL_STARTED_AT) }
        showMenu()

        composeTestRule.runOnIdle {
            billing.setState(BillingState(ownedTier = SubscriptionTier.BASIC, error = "Offline"))
        }
        composeTestRule.onNodeWithText("Basic").assertIsDisplayed()
        composeTestRule.onNodeWithText("Testphase", substring = true).assertDoesNotExist()
    }

    @Test
    fun `unknown active subscription overrides trial and free badges even during billing errors`() {
        runBlocking { settingsRepository.startTrialIfNeeded(now = TRIAL_STARTED_AT) }
        billing.setState(BillingState(hasActiveSubscription = true, isReady = true))
        showMenu()

        composeTestRule.onNodeWithText("Abo aktiv").assertIsDisplayed()
        composeTestRule.onNodeWithText("Testphase", substring = true).assertDoesNotExist()
        composeTestRule.runOnIdle {
            clock.advanceTo(TRIAL_STARTED_AT + TRIAL_DURATION_DAYS * TRIAL_DAY_MILLIS)
            billing.setState(billing.state.value.copy(isReady = false, error = "Offline"))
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
            override val trialRecordFlow: Flow<TrialRecord> = flow {
                throw IOException("Storage unavailable")
            }
        }
        billing.setState(BillingState(ownedTier = SubscriptionTier.POWER, isReady = true))
        showMenu(SettingsRepository(settings, clock))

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
