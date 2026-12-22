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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import media.valo.tower_android.ENGLISH
import media.valo.tower_android.FakeBillingDataSource
import media.valo.tower_android.FakeCredentialDataSource
import media.valo.tower_android.FakeProfileDataSource
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.GERMAN
import media.valo.tower_android.data.local.preferences.PreferencesManager
import media.valo.tower_android.data.local.preferences.credentials.CredentialRepository
import media.valo.tower_android.data.local.preferences.profile.ProfileRepository
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TRIAL_DURATION_DAYS
import media.valo.tower_android.model.dummyRedeemedVoucher
import media.valo.tower_android.text
import media.valo.tower_android.ui.elements.MenuViewModel
import media.valo.tower_android.ui.routes.news.NewsScreen
import media.valo.tower_android.ui.routes.pricing.SubscriptionTierCard
import media.valo.tower_android.ui.routes.vouchers.VoucherContent
import media.valo.tower_android.ui.routes.vouchers.VoucherUiState
import media.valo.tower_android.ui.theme.TowerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.days

//
//  LocalizationRobolectricTest.kt
//  Tower_Android
//

/** What the French device language falls back to, since the app has no French resources. */
private const val FRENCH = "fr-rFR"

/**
 * Tests that screens follow the language of the device: English, German, and English as the
 * default for every other language.
 */
@OptIn(kotlin.time.ExperimentalTime::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LocalizationRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val offer = SubscriptionOffer(
        tier = SubscriptionTier.MINI,
        name = "Mini",
        description = "Store description",
        formattedPrice = "9.99 €"
    )

    private fun showTierCard(offer: SubscriptionOffer?, isLoading: Boolean, isOwned: Boolean = false) {
        composeTestRule.setContent {
            TowerTheme {
                SubscriptionTierCard(
                    tier = SubscriptionTier.MINI,
                    offer = offer,
                    isLoading = isLoading,
                    isOwned = isOwned,
                    canPurchase = true
                )
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun showVoucher(state: VoucherUiState) {
        composeTestRule.setContent {
            TowerTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    VoucherContent(
                        state = state,
                        onCodeChange = {},
                        onRedeem = {},
                        onRedeemAnother = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private val receipt = dummyRedeemedVoucher.copy(name = "Welcome", minutes = 125)

    @Test
    @Config(qualifiers = ENGLISH)
    fun `tier card is English on an English device`() {
        showTierCard(offer, isLoading = false)

        composeTestRule.onNodeWithText("20 minutes per month").assertIsDisplayed()
        composeTestRule.onNodeWithText("9.99 € per month").assertIsDisplayed()
        composeTestRule.onNodeWithText("Subscribe to Mini").assertIsDisplayed()
        // The store's own description is shown as the store provided it.
        composeTestRule.onNodeWithText("Store description").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = GERMAN)
    fun `tier card is German on a German device`() {
        showTierCard(offer, isLoading = false)

        composeTestRule.onNodeWithText("20 Minuten pro Monat").assertIsDisplayed()
        composeTestRule.onNodeWithText("9.99 € pro Monat").assertIsDisplayed()
        composeTestRule.onNodeWithText("Mini abonnieren").assertIsDisplayed()
        composeTestRule.onNodeWithText("Store description").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = FRENCH)
    fun `tier card falls back to English on an unsupported language`() {
        showTierCard(offer = null, isLoading = true)

        composeTestRule.onNodeWithText("20 minutes per month").assertIsDisplayed()
        composeTestRule.onNodeWithText("Loading price…").assertIsDisplayed()
        composeTestRule.onNodeWithText("Subscribe to Mini").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = ENGLISH)
    fun `tier card says which subscription is active in English`() {
        showTierCard(offer, isLoading = false, isOwned = true)

        composeTestRule.onNodeWithText("Active subscription").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = ENGLISH)
    fun `voucher form and receipt are English with formatted arguments on an English device`() {
        showVoucher(VoucherUiState())
        composeTestRule.onNodeWithText("Redeem voucher").assertIsDisplayed()
        composeTestRule.onNodeWithText("Voucher code").assertIsDisplayed()
        composeTestRule.onNodeWithText("Redeem").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = ENGLISH)
    fun `voucher receipt is English with pluralized balance`() {
        showVoucher(VoucherUiState(receipt = receipt))

        composeTestRule.onNodeWithText("Voucher redeemed successfully.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Balance: 125 minutes").assertIsDisplayed()
        composeTestRule.onNodeWithText("Redeem another voucher").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = GERMAN)
    fun `voucher receipt pluralizes a single minute in German`() {
        showVoucher(VoucherUiState(receipt = receipt.copy(minutes = 1)))

        composeTestRule.onNodeWithText("Guthaben: 1 Minute").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = ENGLISH)
    fun `voucher error is resolved when it is shown`() {
        showVoucher(
            VoucherUiState(
                code = "bad",
                error = media.valo.tower_android.utils.UiText.string(
                    media.valo.tower_android.R.string.voucher_error_format,
                    "ABCD-2345"
                )
            )
        )

        composeTestRule
            .onNodeWithText("Please enter a voucher code in the format ABCD-2345.")
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = ENGLISH)
    fun `news screen shows the release notes in English with their markup rendered`() {
        composeTestRule.setContent { NewsScreen(modifier = Modifier.fillMaxSize()) }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("News").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("You can now redeem vouchers right in the app", substring = true)
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText("New: minute packages and open source", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText("The first version of TOWER Fernassistenz.", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("<b>", substring = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = FRENCH)
    fun `news screen falls back to English release notes`() {
        composeTestRule.setContent { NewsScreen(modifier = Modifier.fillMaxSize()) }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("You can now redeem vouchers right in the app", substring = true)
            .assertIsDisplayed()
    }

    private fun badge(state: BillingState, trialStartedAt: Long?): String? {
        val viewModel = MenuViewModel(
            preferencesManager = PreferencesManager(
                settingsRepository = SettingsRepository(FakeSettingsDataSource(trialStartedAt)),
                credentialRepository = CredentialRepository(FakeCredentialDataSource()),
                profileRepository = ProfileRepository(FakeProfileDataSource())
            ),
            billingRepository = BillingRepository(FakeBillingDataSource(initialState = state))
        )
        return runBlocking { viewModel.subscriptionBadgeFlow.first() }?.text()
    }

    @Test
    @Config(qualifiers = ENGLISH)
    fun `subscription badge is English with plural trial days`() {
        val now = System.currentTimeMillis()

        assertEquals("Trial: $TRIAL_DURATION_DAYS days", badge(BillingState(), now))
        assertEquals("Trial: 1 day", badge(BillingState(), now - (TRIAL_DURATION_DAYS - 1).days.inWholeMilliseconds - 1))
        assertEquals("Free", badge(BillingState(), now - TRIAL_DURATION_DAYS.days.inWholeMilliseconds - 1))
        assertEquals("Subscription active", badge(BillingState(hasActiveSubscription = true), now))
        assertEquals("Subscription suspended", badge(BillingState(hasSuspendedSubscription = true), now))
        assertEquals("Purchase pending", badge(BillingState(hasPendingPurchase = true), now))
        assertEquals("Basic", badge(BillingState(ownedTier = SubscriptionTier.BASIC), now))
    }

    @Test
    @Config(qualifiers = GERMAN)
    fun `subscription badge is German with plural trial days`() {
        val now = System.currentTimeMillis()

        assertEquals("Testphase: $TRIAL_DURATION_DAYS Tage", badge(BillingState(), now))
        assertEquals("Testphase: 1 Tag", badge(BillingState(), now - (TRIAL_DURATION_DAYS - 1).days.inWholeMilliseconds - 1))
        assertEquals("Kostenlos", badge(BillingState(), now - TRIAL_DURATION_DAYS.days.inWholeMilliseconds - 1))
        assertEquals("Abo aktiv", badge(BillingState(hasActiveSubscription = true), now))
        assertEquals("Abo ausgesetzt", badge(BillingState(hasSuspendedSubscription = true), now))
        assertEquals("Kauf ausstehend", badge(BillingState(hasPendingPurchase = true), now))
    }

}
