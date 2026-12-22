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
import android.content.res.Configuration
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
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
import media.valo.tower_android.data.remote.billing.BillingDataSource
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.data.remote.tower.TowerDataSource
import media.valo.tower_android.data.remote.tower.TowerRepository
import media.valo.tower_android.model.RedeemedVoucher
import media.valo.tower_android.model.dummyRedeemedVoucher
import media.valo.tower_android.text
import media.valo.tower_android.ui.routes.vouchers.VoucherViewModel
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TRIAL_DURATION_DAYS
import media.valo.tower_android.utils.UiText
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
import java.io.IOException
import java.util.Locale
import kotlin.time.Duration.Companion.days

//
//  PricingScreenRobolectricTest.kt
//  Tower_Android
//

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
@Config(application = Application::class, qualifiers = GERMAN)
class PricingScreenRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /**
     * The settings behind the screen, with the trial started and the notice still owed.
     */
    private val trialStartedAt = System.currentTimeMillis()
    private val settingsRepository = SettingsRepository(
        FakeSettingsDataSource(trialStartedAt = trialStartedAt)
    )
    private val lifecycleOwner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this).apply {
            currentState = Lifecycle.State.RESUMED
        }
    }
    private var visible by mutableStateOf(true)

    /** A language that replaces the configured one while the screen is shown, like an app language change. */
    private var language by mutableStateOf<Locale?>(null)
    private val snackbarHostState = SnackbarHostState()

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

    private fun pricingScroller() = composeTestRule.onNode(
        SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    )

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
        billing: BillingDataSource = FakeBillingDataSource(offers),
        settings: SettingsRepository = settingsRepository,
        tower: TowerDataSource = FakeTowerDataSource(),
        fontScale: Float = 1f,
        onContinue: () -> Unit = {}
    ): PricingViewModel {
        val viewModel = PricingViewModel(
            billingRepository = BillingRepository(billing),
            settingsRepository = settings,
            appScope = appScope
        )
        viewModelStore.put("pricing", viewModel)
        val voucherViewModel = VoucherViewModel(TowerRepository(tower))
        viewModelStore.put("voucher", voucherViewModel)
        composeTestRule.setContent {
            if (visible) {
                val baseContext = LocalContext.current
                val baseConfiguration = LocalConfiguration.current
                val configuration = language?.let { locale ->
                    Configuration(baseConfiguration).apply { setLocale(locale) }
                } ?: baseConfiguration
                val context = if (language == null) baseContext else {
                    baseContext.createConfigurationContext(configuration)
                }
                CompositionLocalProvider(
                    LocalContext provides context,
                    LocalConfiguration provides configuration,
                    LocalLifecycleOwner provides lifecycleOwner,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale)
                ) {
                    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
                        PricingScreen(
                            isTrialJustStarted = isTrialJustStarted,
                            snackbarHostState = snackbarHostState,
                            modifier = Modifier.padding(padding).fillMaxSize(),
                            viewModel = viewModel,
                            voucherViewModel = voucherViewModel,
                            onContinue = onContinue
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        return viewModel
    }

    /** The voucher uses the pricing scroller and remains independent of billing and refresh. */
    @Test
    @Config(qualifiers = "$GERMAN-w640dp-h320dp-land")
    fun `redeems at bottom of subscription with large text while billing is unavailable`() {
        val codes = mutableListOf<String>()
        val pending = CompletableDeferred<RedeemedVoucher>()
        val tower = object : TowerDataSource by FakeTowerDataSource() {
            override suspend fun redeemVoucher(code: String): RedeemedVoucher {
                codes += code
                return pending.await()
            }
        }
        val vm = showPricing(null, tower = tower, fontScale = 2f)
        composeTestRule.runOnIdle { snackbarHostState.currentSnackbarData?.dismiss() }
        val guarantee = composeTestRule.onNodeWithText("Erfolgsgarantie:", substring = true)
        val voucher = composeTestRule.onNodeWithText("Gutschein einlösen")
        assertTrue(voucher.fetchSemanticsNode().positionInRoot.y >
            guarantee.fetchSemanticsNode().positionInRoot.y)
        composeTestRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        ).assertCountEquals(1)
        voucher.performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Gutscheincode").performScrollTo()
            .performTextInput("abcd-2345")
        composeTestRule.onNodeWithText("Einlösen").performScrollTo().assertIsEnabled().performClick()
        composeTestRule.onNodeWithText("Gutschein wird eingelöst …")
            .performScrollTo().assertIsDisplayed()
        composeTestRule.runOnIdle {
            vm.refresh()
            assertEquals(listOf("ABCD-2345"), codes)
            pending.complete(dummyRedeemedVoucher)
        }
        composeTestRule.onNodeWithText("Gutschein erfolgreich eingelöst.")
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(dummyRedeemedVoucher.name)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Guthaben: ${dummyRedeemedVoucher.minutes} Minuten")
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Gültig bis:", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.runOnIdle { vm.refresh() }
        composeTestRule.runOnIdle { snackbarHostState.currentSnackbarData?.dismiss() }
        composeTestRule.onNodeWithText("Weiteren Gutschein einlösen")
            .performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Einlösen").performScrollTo().assertIsNotEnabled()
        assertEquals(listOf("ABCD-2345"), codes)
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
        val startedAt = MutableStateFlow<Long?>(null)
        val settings = object : SettingsDataSource by FakeSettingsDataSource() {
            override val trialStartedAtFlow = startedAt
        }
        showPricing(offers, settings = SettingsRepository(settings))
        assertAllPurchasesEnabled()

        composeTestRule.runOnIdle { startedAt.value = trialStartedAt }
        assertAllPurchasesEnabled()
        composeTestRule.onNodeWithText("Deine Testphase läuft noch $TRIAL_DURATION_DAYS Tage.")
            .performScrollTo().assertIsDisplayed()

        composeTestRule.runOnIdle { startedAt.value = 0L }
        assertAllPurchasesEnabled()
        composeTestRule.onNodeWithText("Deine kostenlose Testphase ist beendet.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `menu entry shows current remaining days including singular`() {
        val settings = SettingsRepository(FakeSettingsDataSource(
            trialStartedAt = trialStartedAt - (TRIAL_DURATION_DAYS - 1).days.inWholeMilliseconds
        ))
        showPricing(offers, settings = settings)

        composeTestRule.onNodeWithText("Deine Testphase läuft noch 1 Tag.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `restored start argument cannot announce an expired trial`() {
        val settings = SettingsRepository(FakeSettingsDataSource(trialStartedAt = 0L))
        showPricing(offers, isTrialJustStarted = true, settings = settings)

        composeTestRule.onNodeWithText("Testphase hat begonnen", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Deine kostenlose Testphase ist beendet.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `free choice works offline calls navigation and acknowledges expiry without a purchase`() {
        val settings = SettingsRepository(FakeSettingsDataSource(trialStartedAt = 0L))
        val billing = FakeBillingDataSource(offers = null).apply { refreshError = TestMessages.offline }
        var continued = false
        showPricing(null, billing = billing, settings = settings, onContinue = { continued = true })

        composeTestRule.onNodeWithText("Kostenlos weiter nutzen")
            .performScrollTo().assertIsEnabled().performClick()

        composeTestRule.runOnIdle {
            assertTrue(continued)
            assertTrue(runBlocking { settings.trialExpiryNoticeSeenFlow.first() })
            assertTrue(billing.launchedTiers.isEmpty())
            assertEquals(1, billing.refreshCount)
        }
        for (tier in SubscriptionTier.entries) {
            composeTestRule.onNodeWithText("${tier.title} abonnieren").assertIsNotEnabled()
        }
    }

    @Test
    fun `foreground and screen reentry refresh the same view model without querying billing`() {
        var startedAt = trialStartedAt
        val settings = object : SettingsDataSource by FakeSettingsDataSource() {
            override val trialStartedAtFlow = flow { emit(startedAt) }
        }
        val billing = FakeBillingDataSource(offers)
        showPricing(offers, billing = billing, settings = SettingsRepository(settings))
        composeTestRule.onNodeWithText("Deine Testphase läuft noch 10 Tage.")
            .performScrollTo().assertIsDisplayed()

        composeTestRule.runOnIdle {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.CREATED
            startedAt = trialStartedAt - 9.days.inWholeMilliseconds
        }
        composeTestRule.runOnIdle {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.onNodeWithText("Deine Testphase läuft noch 1 Tag.")
            .performScrollTo().assertIsDisplayed()

        composeTestRule.runOnIdle {
            visible = false
            startedAt = 0L
        }
        composeTestRule.runOnIdle { visible = true }
        composeTestRule.onNodeWithText("Deine kostenlose Testphase ist beendet.")
            .performScrollTo().assertIsDisplayed()
        assertEquals(1, billing.refreshCount)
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
    fun `owned tier offers management with standard navigation instead of free choice`() {
        val billing = FakeBillingDataSource(
            offers, BillingState(ownedTier = SubscriptionTier.BASIC, isReady = true)
        )
        var continued = false
        showPricing(offers, billing = billing, onContinue = { continued = true })

        composeTestRule.onNodeWithText("Dein Abo Basic ist aktiv.", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Die kostenlose Nutzung kündigt kein bestehendes Abo", substring = true)
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(
            "Ein Tarifwechsel ist in der App nicht möglich. " +
                "Verwalten oder kündigen kannst du es bei Google Play."
        ).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Abo bei Google Play verwalten")
            .performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithText("Kostenlos weiter nutzen").assertDoesNotExist()
        composeTestRule.onNodeWithText("Aktives Abo").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Mini abonnieren").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Power abonnieren").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Zurück").assertDoesNotExist()
        composeTestRule.runOnIdle {
            assertFalse(continued)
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
        composeTestRule.onNodeWithText("Zurück").assertDoesNotExist()
        composeTestRule.runOnIdle {
            assertFalse(continued)
            assertTrue(billing.state.value.hasActiveSubscription)
            assertTrue(billing.launchedTiers.isEmpty())
        }
    }

    @Test
    fun `suspended subscription offers management with standard navigation`() {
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
        composeTestRule.onNodeWithText("Zurück").assertDoesNotExist()
        composeTestRule.runOnIdle {
            assertFalse(continued)
            assertTrue(billing.state.value.hasSuspendedSubscription)
            assertTrue(billing.launchedTiers.isEmpty())
        }
    }

    @Test
    fun `pull to refresh restores purchases and prices after a billing error`() {
        val billing = FakeBillingDataSource(null).apply { refreshError = TestMessages.offline }
        showPricing(null, billing = billing)
        composeTestRule.onNodeWithText(TestMessages.offline.text(), substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Mini abonnieren").assertIsNotEnabled()

        composeTestRule.runOnIdle {
            billing.offers = offers
            billing.refreshError = null
        }
        composeTestRule.onNodeWithText("Erneut laden / Käufe wiederherstellen").assertDoesNotExist()
        composeTestRule.onNodeWithText("Unsere Abos").performScrollTo()
        pricingScroller().performTouchInput { swipeDown() }

        assertAllPurchasesEnabled()
        composeTestRule.onNodeWithText(TestMessages.offline.text(), substring = true).assertDoesNotExist()
        composeTestRule.runOnIdle { assertEquals(2, billing.refreshCount) }
    }

    @Test
    fun `refresh indicator tracks a single restoration and stops after failure`() {
        val fake = FakeBillingDataSource(offers)
        var ready = CompletableDeferred(Unit)
        var refreshes = 0
        val billing = object : BillingDataSource by fake {
            override suspend fun refreshPurchases() {
                refreshes++
                ready.await()
                fake.refreshPurchases()
            }
        }
        val vm = showPricing(offers, billing = billing)
        composeTestRule.runOnIdle { ready = CompletableDeferred() }
        pricingScroller().performTouchInput { swipeDown() }
        composeTestRule.runOnIdle {
            assertTrue(vm.isLoading)
            assertEquals(2, refreshes)
        }
        composeTestRule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
            .assertIsDisplayed()
        composeTestRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
            .assertDoesNotExist()
        pricingScroller().performTouchInput { swipeDown() }
        composeTestRule.runOnIdle {
            assertEquals(2, refreshes)
            fake.refreshError = TestMessages.offline
            ready.complete(Unit)
        }
        composeTestRule.runOnIdle { assertFalse(vm.isLoading) }
        composeTestRule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(TestMessages.offline.text()).assertIsDisplayed()
        composeTestRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
            .assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `accessibility refresh action restores ownership and reloads trial days`() {
        var startedAt = trialStartedAt
        val settings = object : SettingsDataSource by FakeSettingsDataSource() {
            override val trialStartedAtFlow = flow { emit(startedAt) }
        }
        val billing = FakeBillingDataSource(offers)
        showPricing(offers, billing = billing, settings = SettingsRepository(settings))
        composeTestRule.runOnIdle { startedAt = 0L }

        composeTestRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
            .performCustomAccessibilityActionWithLabel("Abos aktualisieren und Käufe wiederherstellen")

        composeTestRule.onNodeWithText("Deine kostenlose Testphase ist beendet.").assertIsDisplayed()
        composeTestRule.runOnIdle { assertEquals(2, billing.refreshCount) }
    }

    @Test
    fun `purchase failure is visible and can be dismissed`() {
        val billing = FakeBillingDataSource(offers).apply { launchError = TestMessages.purchaseFailed }
        showPricing(offers, billing = billing)
        composeTestRule.onNodeWithText("Mini abonnieren").performScrollTo().performClick()

        composeTestRule.onNodeWithText(TestMessages.purchaseFailed.text()).assertIsDisplayed()
        composeTestRule.onNodeWithText("Fehlermeldung schließen").assertDoesNotExist()
        composeTestRule.runOnIdle {
            assertEquals(TestMessages.purchaseFailed.text(), snackbarHostState.currentSnackbarData!!.visuals.message)
            snackbarHostState.currentSnackbarData!!.dismiss()
        }
        composeTestRule.onNodeWithText(TestMessages.purchaseFailed.text()).assertDoesNotExist()
        assertAllPurchasesEnabled()

        composeTestRule.onNodeWithText("Mini abonnieren").performScrollTo().performClick()
        composeTestRule.onNodeWithText(TestMessages.purchaseFailed.text()).assertIsDisplayed()
    }

    @Test
    fun `successful purchase state removes the previous launch failure without dismissal`() {
        val billing = FakeBillingDataSource(offers).apply { launchError = TestMessages.purchaseFailed }
        showPricing(offers, billing = billing)
        composeTestRule.onNodeWithText("Mini abonnieren").performScrollTo().performClick()
        composeTestRule.onNodeWithText(TestMessages.purchaseFailed.text()).assertIsDisplayed()

        composeTestRule.runOnIdle {
            billing.setState(BillingState(ownedTier = SubscriptionTier.MINI, isReady = true))
        }

        composeTestRule.onNodeWithText(TestMessages.purchaseFailed.text()).assertDoesNotExist()
        composeTestRule.onNodeWithText("Dein Abo Mini ist aktiv.").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Zurück").assertDoesNotExist()
    }

    @Test
    fun `new failures replace the current snackbar and survive its dismissal`() {
        val billing = FakeBillingDataSource(offers)
        showPricing(offers, billing = billing)
        composeTestRule.runOnIdle {
            billing.setState(billing.state.value.copy(error = TestMessages.first))
        }
        composeTestRule.onNodeWithText(TestMessages.first.text()).assertIsDisplayed()
        val previousSnackbar = snackbarHostState.currentSnackbarData!!

        composeTestRule.runOnIdle {
            billing.setState(billing.state.value.copy(error = TestMessages.second))
        }
        composeTestRule.onNodeWithText(TestMessages.second.text()).assertIsDisplayed()
        composeTestRule.runOnIdle { previousSnackbar.dismiss() }

        composeTestRule.onNodeWithText(TestMessages.first.text()).assertDoesNotExist()
        composeTestRule.onNodeWithText(TestMessages.second.text()).assertIsDisplayed()
        assertEquals(TestMessages.second, billing.state.value.error)
    }

    @Test
    fun `trial read failure uses snackbar and omits stale trial status until retry`() {
        var failing = false
        val settings = object : SettingsDataSource by FakeSettingsDataSource() {
            override val trialStartedAtFlow = flow {
                if (failing) throw IOException("Storage unavailable")
                emit(trialStartedAt)
            }
        }
        val vm = showPricing(offers, settings = SettingsRepository(settings))
        composeTestRule.onNodeWithText("Deine Testphase läuft noch 10 Tage.").assertIsDisplayed()

        composeTestRule.runOnIdle {
            failing = true
            vm.refreshTrial()
        }
        composeTestRule.onNodeWithText("Die verbleibende Testphase konnte nicht geladen werden.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Deine Testphase läuft noch 10 Tage.").assertDoesNotExist()
        composeTestRule.runOnIdle { snackbarHostState.currentSnackbarData!!.dismiss() }
        composeTestRule.onNodeWithText("Testphase wird geladen…").assertDoesNotExist()
        composeTestRule.onNodeWithText("Deine Testphase läuft noch 10 Tage.").assertDoesNotExist()

        composeTestRule.runOnIdle {
            failing = false
            vm.refreshTrial()
        }
        composeTestRule.onNodeWithText("Deine Testphase läuft noch 10 Tage.").assertIsDisplayed()
    }

    @Test
    fun `leaving pricing dismisses its snackbar while retaining the failure for reentry`() {
        val billing = FakeBillingDataSource(offers)
        showPricing(offers, billing = billing)
        composeTestRule.runOnIdle { billing.setState(billing.state.value.copy(error = TestMessages.first)) }
        composeTestRule.onNodeWithText(TestMessages.first.text()).assertIsDisplayed()

        composeTestRule.runOnIdle { visible = false }
        composeTestRule.runOnIdle {
            assertEquals(null, snackbarHostState.currentSnackbarData)
            assertEquals(TestMessages.first, billing.state.value.error)
            visible = true
        }
        composeTestRule.onNodeWithText(TestMessages.first.text()).assertIsDisplayed()
    }

    @Test
    fun `retained failure is shown again in the new language and is still cleared by dismissal`() {
        val billing = FakeBillingDataSource(offers)
        val vm = showPricing(offers, billing = billing)
        composeTestRule.runOnIdle { billing.setState(billing.state.value.copy(error = TestMessages.first)) }
        composeTestRule.onNodeWithText("Bitte warte, bis der aktuelle Vorgang abgeschlossen ist.").assertIsDisplayed()

        composeTestRule.runOnIdle { language = Locale.ENGLISH }

        composeTestRule.onNodeWithText("Please wait until the current operation has finished.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Bitte warte, bis der aktuelle Vorgang abgeschlossen ist.").assertDoesNotExist()
        composeTestRule.runOnIdle {
            assertEquals(
                "Please wait until the current operation has finished.",
                snackbarHostState.currentSnackbarData!!.visuals.message
            )
            // Resolving the message again must not have cleared the retained error.
            assertEquals(TestMessages.first, billing.state.value.error)
            assertEquals(listOf(TestMessages.first), vm.errors)
            snackbarHostState.currentSnackbarData!!.dismiss()
        }

        composeTestRule.onNodeWithText("Please wait until the current operation has finished.").assertDoesNotExist()
        composeTestRule.runOnIdle {
            assertEquals(null, billing.state.value.error)
            assertEquals(emptyList<UiText>(), vm.errors)
        }
    }

    private fun assertAllPurchasesEnabled() {
        for (tier in SubscriptionTier.entries) {
            composeTestRule.onNodeWithText("${tier.title} abonnieren")
                .performScrollTo().assertIsEnabled()
        }
    }
}
