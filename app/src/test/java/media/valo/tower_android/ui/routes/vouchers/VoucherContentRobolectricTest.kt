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

package media.valo.tower_android.ui.routes.vouchers

import android.app.Application
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import media.valo.tower_android.FakeTowerDataSource
import media.valo.tower_android.data.remote.tower.TowerDataSource
import media.valo.tower_android.data.remote.tower.TowerRepository
import media.valo.tower_android.model.RedeemedVoucher
import media.valo.tower_android.model.dummyRedeemedVoucher
import media.valo.tower_android.ui.theme.TowerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Date

/** Exercises the real form and ViewModel with in-memory redemption and accessible feedback. */
@OptIn(kotlin.time.ExperimentalTime::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "de-rDE")
class VoucherContentRobolectricTest {
    /** Scrolling host for the embedded voucher content. */
    @get:Rule
    val compose = createComposeRule()

    private val store = ViewModelStore()
    private val codes = mutableListOf<String>()
    private val fontScale = mutableStateOf(1f)

    /** Dispose pending destination requests after each test. */
    @After
    fun tearDown() {
        store.clear()
    }

    private fun showScreen(redeem: suspend (String) -> RedeemedVoucher = { dummyRedeemedVoucher }) {
        val source = object : TowerDataSource by FakeTowerDataSource() {
            override suspend fun redeemVoucher(code: String): RedeemedVoucher {
                codes += code
                return redeem(code)
            }
        }
        val vm = VoucherViewModel(TowerRepository(source))
        store.put("voucher", vm)
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale.value)
            ) {
                TowerTheme {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        VoucherContent(
                            state = vm.state,
                            onCodeChange = vm::updateCode,
                            onRedeem = vm::redeem,
                            onRedeemAnother = vm::redeemAnother
                        )
                    }
                }
            }
        }
    }

    /** Button submission locks both controls, then shows server terms until explicitly reset. */
    @Test
    fun `submits once and keeps name allowance and localized expiry visible`() {
        val pending = CompletableDeferred<RedeemedVoucher>()
        val receipt = dummyRedeemedVoucher.copy(name = "Sommeraktion", minutes = 125)
        showScreen { pending.await() }
        compose.onNodeWithText("Einlösen").assertIsNotEnabled()
        compose.onNodeWithText("Gutscheincode").performTextInput("abcd-2345")
        compose.onNodeWithText("Einlösen").assertIsEnabled().performClick()
        compose.onNodeWithText("Gutscheincode").assertIsNotEnabled()
        compose.onNodeWithText("Einlösen").assertIsNotEnabled()
        compose.onNodeWithText("Gutschein wird eingelöst …").assertIsDisplayed()
        assertEquals(listOf("ABCD-2345"), codes)

        compose.runOnIdle { pending.complete(receipt) }
        compose.onNodeWithText("Gutschein erfolgreich eingelöst.").assertIsDisplayed()
        compose.onNodeWithText("Sommeraktion").assertIsDisplayed()
        compose.onNodeWithText("Guthaben: 125 Minuten").assertIsDisplayed()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val expiry = Date(receipt.validUntil.toEpochMilliseconds())
        val expectedExpiry = "Gültig bis: ${DateFormat.getDateFormat(context).format(expiry)}, " +
            DateFormat.getTimeFormat(context).format(expiry)
        compose.onNodeWithText(expectedExpiry).assertIsDisplayed()
        compose.onNodeWithText("Gutschein erfolgreich eingelöst.").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        )
        compose.onNodeWithText("Gutscheincode").assertDoesNotExist()

        // Recomposition with larger text neither resubmits nor hides the receipt or reset action.
        compose.runOnIdle { fontScale.value = 2f }
        compose.onNodeWithText(expectedExpiry).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Weiteren Gutschein einlösen")
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Einlösen").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Sommeraktion").assertDoesNotExist()
        assertEquals(1, codes.size)
    }

    /** Keyboard submission shares validation and request behavior with the button. */
    @Test
    fun `keyboard action validates then redeems the corrected code`() {
        showScreen()
        compose.onNodeWithText("Gutscheincode").performTextInput("bad")
        compose.onNodeWithText("Gutscheincode").performImeAction()
        compose.onNodeWithText("Bitte gib einen Gutscheincode im Format ABCD-2345 ein.")
            .assertIsDisplayed()
        assertEquals(0, codes.size)

        compose.onNodeWithText("Gutscheincode").performTextReplacement("WXYZ-6789")
        compose.onNodeWithText("Bitte gib einen Gutscheincode im Format ABCD-2345 ein.")
            .assertDoesNotExist()
        compose.onNodeWithText("Gutscheincode").performImeAction()
        compose.onNodeWithText("Gutschein erfolgreich eingelöst.").assertIsDisplayed()
        assertEquals(listOf("WXYZ-6789"), codes)
    }

    /** Unconfirmed outcomes stay visible and announced, with the entered code available for editing. */
    @Test
    fun `network uncertainty is announced without a false success`() {
        showScreen { throw IOException("Simulated lost response") }
        compose.onNodeWithText("Gutscheincode").performTextInput("ABCD-2345")
        compose.onNodeWithText("Einlösen").performClick()

        compose.onNodeWithText("Der Gutschein könnte bereits eingelöst sein.", substring = true)
            .assertIsDisplayed().assert(
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
            )
        compose.onNodeWithText("Gutschein erfolgreich eingelöst.").assertDoesNotExist()
        compose.onNodeWithText("ABCD-2345").assertIsDisplayed()
        compose.onNodeWithText("Gutscheincode").assertIsEnabled()
        compose.onNodeWithText("Einlösen").assertIsEnabled()
        assertEquals(1, codes.size)
    }
}
