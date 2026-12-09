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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import media.valo.tower_android.FakeBillingDataSource
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.FakeTrialClock
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TRIAL_DURATION_DAYS
import media.valo.tower_android.model.TRIAL_DAY_MILLIS
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

//
//  PricingScreenRobolectricTest.kt
//  Tower_Android
//

/**
 * When the trial behind the screen started, in epoch milliseconds.
 */
private const val TRIAL_STARTED_AT = 1_700_000_000_000L

/**
 * The offers the store answers with when it can be reached.
 */
private val offers = listOf(
    SubscriptionOffer(
        tier = SubscriptionTier.MINI,
        name = "TOWER Mini",
        description = "Für den gelegentlichen Bedarf.",
        formattedPrice = "9,99 €"
    ),
    SubscriptionOffer(
        tier = SubscriptionTier.BASIC,
        name = "TOWER Basic",
        description = "Für den regelmäßigen Bedarf.",
        formattedPrice = "19,99 €"
    ),
    SubscriptionOffer(
        tier = SubscriptionTier.POWER,
        name = "TOWER Power",
        description = "Für den täglichen Bedarf.",
        formattedPrice = "34,99 €"
    )
)

/**
 * Tests for what the pricing screen puts on the screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PricingScreenRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /**
     * The settings behind the screen, with the trial started and the notice still owed.
     */
    private val clock = FakeTrialClock(TRIAL_STARTED_AT)
    private val settingsRepository = SettingsRepository(
        FakeSettingsDataSource(), clock
    ).apply {
        runBlocking { startTrialIfNeeded(now = TRIAL_STARTED_AT) }
    }

    /**
     * Stands in for the app scope.
     *
     * Unconfined, so that what the screen hands off to it has run by the time the screen is idle,
     * as nothing behind the fakes ever suspends.
     */
    private val appScope = CoroutineScope(Dispatchers.Unconfined)
    private val viewModelStore = ViewModelStore()

    @After
    fun tearDown() {
        viewModelStore.clear()
        appScope.cancel()
    }

    /**
     * Show the pricing screen against a store in a given state.
     *
     * @param offers                The offers the store answers with, or `null` for an unreachable
     *                              store.
     * @param isTrialJustStarted    Whether the screen is shown right after the first call.
     */
    private fun showPricing(
        offers: List<SubscriptionOffer>?,
        isTrialJustStarted: Boolean = false,
        billing: FakeBillingDataSource = FakeBillingDataSource(offers),
        settings: SettingsRepository = settingsRepository,
        onContinue: () -> Unit = {}
    ): PricingViewModel {
        val viewModel = PricingViewModel(
            billingRepository = BillingRepository(billing),
            settingsRepository = settings,
            appScope = appScope
        )
        viewModelStore.put("pricing", viewModel)
        composeTestRule.setContent {
            PricingScreen(
                isTrialJustStarted = isTrialJustStarted,
                modifier = Modifier.fillMaxSize(),
                viewModel = viewModel,
                onContinue = onContinue
            )
        }
        composeTestRule.waitForIdle()
        return viewModel
    }

    @Test
    fun `shows every tier with its name and price from the store`() {
        showPricing(offers)

        for (offer in offers) {
            composeTestRule.onNodeWithText(offer.name).performScrollTo().assertIsDisplayed()
            composeTestRule
                .onNodeWithText("${offer.formattedPrice} pro Monat")
                .performScrollTo()
                .assertIsDisplayed()
        }
    }

    @Test
    fun `shows the minutes of every tier`() {
        showPricing(offers)

        for (tier in SubscriptionTier.entries) {
            composeTestRule
                .onNodeWithText("${tier.minutesPerMonth} Minuten pro Monat")
                .performScrollTo()
                .assertIsDisplayed()
        }
    }

    @Test
    fun `falls back to the tier names when the store cannot be reached`() {
        showPricing(offers = null)

        for (tier in SubscriptionTier.entries) {
            composeTestRule.onNodeWithText(tier.title).performScrollTo().assertIsDisplayed()
        }
        composeTestRule
            .onAllNodesWithText("Preis derzeit nicht verfügbar")
            .assertCountEquals(SubscriptionTier.entries.size)
    }

    @Test
    fun `falls back per tier when the store is missing some`() {
        val missingTier = SubscriptionTier.POWER
        showPricing(offers.filter { offer -> offer.tier != missingTier })

        for (offer in offers.filter { offer -> offer.tier != missingTier }) {
            composeTestRule
                .onNodeWithText("${offer.formattedPrice} pro Monat")
                .performScrollTo()
                .assertIsDisplayed()
        }
        composeTestRule.onNodeWithText(missingTier.title).performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Preis derzeit nicht verfügbar").assertCountEquals(1)
    }

    @Test
    fun `shows the free minutes and the success guarantee`() {
        showPricing(offers)

        composeTestRule
            .onNodeWithText("5 Minuten Fernassistenz geschenkt", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        // The guarantee is worded by the business, so it is checked word for word.
        composeTestRule
            .onNodeWithText(
                "Erfolgsgarantie: wenn wir gemeinsam nicht erfolgreich waren, werden keine "
                        + "Minuten verbraucht."
            )
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `tells the user about the trial only right after the first call`() {
        showPricing(offers, isTrialJustStarted = true)

        composeTestRule
            .onNodeWithText("Deine kostenlose Testphase hat begonnen und läuft $TRIAL_DURATION_DAYS Tage.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `does not announce trial start when opened from the menu`() {
        showPricing(offers)

        composeTestRule.onNodeWithText("Testphase hat begonnen", substring = true).assertDoesNotExist()
    }

    @Test
    fun `records the trial notice as seen once it has been shown`() = runBlocking {
        showPricing(offers, isTrialJustStarted = true)

        assertFalse(settingsRepository.isTrialNoticePending())
    }

    @Test
    fun `leaves the trial notice owed when opened from the menu`() = runBlocking {
        showPricing(offers)

        assertTrue(settingsRepository.isTrialNoticePending())
    }

    @Test
    fun `buy stays enabled before during and after trial`() {
        val settings = SettingsRepository(FakeSettingsDataSource(), clock)
        showPricing(offers, settings = settings)
        assertAllPurchasesEnabled()

        composeTestRule.runOnIdle {
            runBlocking { settings.startTrialIfNeeded(TRIAL_STARTED_AT) }
        }
        assertAllPurchasesEnabled()
        composeTestRule.onNodeWithText("Deine Testphase läuft noch $TRIAL_DURATION_DAYS Tage.")
            .performScrollTo().assertIsDisplayed()

        composeTestRule.runOnIdle {
            clock.advanceTo(TRIAL_STARTED_AT + TRIAL_DURATION_DAYS * TRIAL_DAY_MILLIS)
        }
        assertAllPurchasesEnabled()
        composeTestRule.onNodeWithText("Deine kostenlose Testphase ist beendet.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `menu entry shows live remaining days including singular`() {
        clock.advanceTo(TRIAL_STARTED_AT + (TRIAL_DURATION_DAYS - 1) * TRIAL_DAY_MILLIS)
        showPricing(offers)

        composeTestRule.onNodeWithText("Deine Testphase läuft noch 1 Tag.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `restored start argument cannot announce an expired trial`() {
        clock.advanceTo(TRIAL_STARTED_AT + TRIAL_DURATION_DAYS * TRIAL_DAY_MILLIS)
        showPricing(offers, isTrialJustStarted = true)

        composeTestRule.onNodeWithText("Testphase hat begonnen", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Deine kostenlose Testphase ist beendet.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `free choice works offline calls navigation and acknowledges expiry without a purchase`() {
        clock.advanceTo(TRIAL_STARTED_AT + TRIAL_DURATION_DAYS * TRIAL_DAY_MILLIS)
        val billing = FakeBillingDataSource(offers = null).apply { refreshError = "Offline" }
        var continued = false
        showPricing(null, billing = billing, onContinue = { continued = true })

        composeTestRule.onNodeWithText("Kostenlos weiter nutzen")
            .performScrollTo().assertIsEnabled().performClick()

        composeTestRule.runOnIdle {
            assertTrue(continued)
            assertTrue(runBlocking { settingsRepository.trialExpiryNoticeSeenFlow.first() })
            assertTrue(billing.launchedTiers.isEmpty())
            assertEquals(1, billing.refreshCount)
        }
        for (tier in SubscriptionTier.entries) {
            composeTestRule.onNodeWithText("${tier.title} abonnieren").assertIsNotEnabled()
        }
    }

    @Test
    fun `purchase uses host once and processing disables all tiers`() {
        val billing = FakeBillingDataSource(offers)
        showPricing(offers, billing = billing)

        composeTestRule.onNodeWithText("Mini abonnieren").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Mini abonnieren").performClick()

        composeTestRule.runOnIdle {
            assertEquals(listOf(SubscriptionTier.MINI), billing.launchedTiers)
        }
        for (tier in SubscriptionTier.entries) {
            composeTestRule.onNodeWithText("${tier.title} abonnieren").assertIsNotEnabled()
        }
        composeTestRule.onNodeWithText("Kostenlos weiter nutzen").assertIsEnabled()
    }

    @Test
    fun `pending purchase is visible and blocks all tiers but not free`() {
        val billing = FakeBillingDataSource(
            offers, BillingState(hasPendingPurchase = true, isReady = true)
        )
        showPricing(offers, billing = billing)

        composeTestRule.onNodeWithText("Dein Kauf wartet auf Bestätigung", substring = true)
            .performScrollTo().assertIsDisplayed()
        for (tier in SubscriptionTier.entries) {
            composeTestRule.onNodeWithText("${tier.title} abonnieren").assertIsNotEnabled()
        }
        composeTestRule.onNodeWithText("Kostenlos weiter nutzen").assertIsEnabled()
    }

    @Test
    fun `owned tier offers management and back instead of misleading free choice`() {
        val billing = FakeBillingDataSource(
            offers, BillingState(ownedTier = SubscriptionTier.BASIC, isReady = true)
        )
        var continued = false
        showPricing(offers, billing = billing, onContinue = { continued = true })

        composeTestRule.onNodeWithText("Dein Abo Basic ist aktiv.", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Abo bei Google Play verwalten")
            .performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithText("Kostenlos weiter nutzen").assertDoesNotExist()
        composeTestRule.onNodeWithText("Aktives Abo").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Mini abonnieren").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Power abonnieren").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Zurück").performScrollTo().performClick()
        composeTestRule.runOnIdle {
            assertTrue(continued)
            assertFalse(runBlocking { settingsRepository.trialExpiryNoticeSeenFlow.first() })
            assertEquals(SubscriptionTier.BASIC, billing.state.value.ownedTier)
            assertTrue(billing.launchedTiers.isEmpty())
        }
    }

    @Test
    fun `unknown active subscription offers generic management instead of another purchase`() {
        val billing = FakeBillingDataSource(
            offers, BillingState(hasActiveSubscription = true, isReady = true)
        )
        var continued = false
        showPricing(offers, billing = billing, onContinue = { continued = true })

        composeTestRule.onNodeWithText("Dein Abo ist aktiv.")
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Kostenlos weiter nutzen").assertDoesNotExist()
        composeTestRule.onNodeWithText("Aktives Abo").assertDoesNotExist()
        for (tier in SubscriptionTier.entries) {
            composeTestRule.onNodeWithText("${tier.title} abonnieren").assertIsNotEnabled()
        }
        composeTestRule.onNodeWithText("Abo bei Google Play verwalten")
            .performScrollTo().assertIsEnabled().performClick()
        composeTestRule.runOnIdle {
            val intent = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
            assertEquals("https://play.google.com/store/account/subscriptions", intent.data.toString())
        }
        composeTestRule.onNodeWithText("Zurück").performScrollTo().performClick()
        composeTestRule.runOnIdle {
            assertTrue(continued)
            assertTrue(billing.state.value.hasActiveSubscription)
            assertTrue(billing.launchedTiers.isEmpty())
        }
    }

    @Test
    fun `suspended subscription offers management and back without another purchase`() {
        val billing = FakeBillingDataSource(
            offers, BillingState(hasSuspendedSubscription = true, isReady = true)
        )
        var continued = false
        showPricing(offers, billing = billing, onContinue = { continued = true })

        composeTestRule.onNodeWithText("Ein Abonnement ist pausiert oder ausgesetzt.", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Abo bei Google Play verwalten")
            .performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithText("Aktives Abo").assertDoesNotExist()
        for (tier in SubscriptionTier.entries) {
            composeTestRule.onNodeWithText("${tier.title} abonnieren").assertIsNotEnabled()
        }
        composeTestRule.onNodeWithText("Zurück").performScrollTo().performClick()
        composeTestRule.runOnIdle {
            assertTrue(continued)
            assertTrue(billing.state.value.hasSuspendedSubscription)
            assertTrue(billing.launchedTiers.isEmpty())
        }
    }

    @Test
    fun `billing error offers retry and restore recovers purchases and prices`() {
        val billing = FakeBillingDataSource(null).apply { refreshError = "Keine Verbindung" }
        showPricing(null, billing = billing)
        composeTestRule.onNodeWithText("Keine Verbindung").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Mini abonnieren").assertIsNotEnabled()

        composeTestRule.runOnIdle {
            billing.offers = offers
            billing.refreshError = null
        }
        composeTestRule.onNodeWithText("Erneut laden / Käufe wiederherstellen")
            .performScrollTo().performClick()

        assertAllPurchasesEnabled()
        composeTestRule.onNodeWithText("Keine Verbindung").assertDoesNotExist()
        composeTestRule.runOnIdle { assertEquals(2, billing.refreshCount) }
    }

    @Test
    fun `purchase failure is visible and can be dismissed`() {
        val billing = FakeBillingDataSource(offers).apply { launchError = "Kauf fehlgeschlagen" }
        showPricing(offers, billing = billing)
        composeTestRule.onNodeWithText("Mini abonnieren").performScrollTo().performClick()

        composeTestRule.onNodeWithText("Kauf fehlgeschlagen").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Fehlermeldung schließen").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Kauf fehlgeschlagen").assertDoesNotExist()
        assertAllPurchasesEnabled()
    }

    @Test
    fun `successful purchase state removes the previous launch failure without dismissal`() {
        val billing = FakeBillingDataSource(offers).apply { launchError = "Kauf fehlgeschlagen" }
        showPricing(offers, billing = billing)
        composeTestRule.onNodeWithText("Mini abonnieren").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Kauf fehlgeschlagen").performScrollTo().assertIsDisplayed()

        composeTestRule.runOnIdle {
            billing.setState(BillingState(ownedTier = SubscriptionTier.MINI, isReady = true))
        }

        composeTestRule.onNodeWithText("Kauf fehlgeschlagen").assertDoesNotExist()
        composeTestRule.onNodeWithText("Dein Abo Mini ist aktiv.").performScrollTo().assertIsDisplayed()
    }

    private fun assertAllPurchasesEnabled() {
        for (tier in SubscriptionTier.entries) {
            composeTestRule.onNodeWithText("${tier.title} abonnieren")
                .performScrollTo().assertIsEnabled()
        }
    }
}
