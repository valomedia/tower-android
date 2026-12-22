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
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import media.valo.tower_android.FakeTowerDataSource
import media.valo.tower_android.R
import media.valo.tower_android.data.remote.tower.TowerDataSource
import media.valo.tower_android.data.remote.tower.TowerRepository
import media.valo.tower_android.data.remote.tower.VoucherRedemptionException
import media.valo.tower_android.model.RedeemedVoucher
import media.valo.tower_android.model.dummyRedeemedVoucher
import media.valo.tower_android.utils.UiText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

/** Verifies explicit redemption, input validation, duplicate prevention, and uncertain outcomes. */
@OptIn(kotlin.time.ExperimentalTime::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VoucherViewModelRobolectricTest {
    private val store = ViewModelStore()
    private val codes = mutableListOf<String>()

    /** Cancel any requests still owned by the test destination. */
    @After
    fun tearDown() {
        store.clear()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun createViewModel(
        redeem: suspend (String) -> RedeemedVoucher = { dummyRedeemedVoucher }
    ): VoucherViewModel {
        val source = object : TowerDataSource by FakeTowerDataSource() {
            override suspend fun redeemVoucher(code: String): RedeemedVoucher {
                codes += code
                return redeem(code)
            }
        }
        return VoucherViewModel(TowerRepository(source)).also {
            store.put("voucher", it)
            idle()
        }
    }

    /** Construction and invalid input never send a request, including ambiguous characters. */
    @Test
    fun `requires a canonical code before sending anything`() {
        val vm = createViewModel()
        assertEquals(VoucherUiState(), vm.state)
        assertTrue(codes.isEmpty())

        for (invalid in listOf("", "   ", "ABCD2345", "ABCI-2345", "ABCO-2345", "ABCD-0123")) {
            vm.updateCode(invalid)
            assertNull(vm.state.error)
            vm.redeem()
            idle()
            assertEquals(UiText.string(R.string.voucher_error_format, "ABCD-2345"), vm.state.error)
            assertEquals(invalid, vm.state.code)
            assertFalse(vm.state.isSubmitting)
            assertNull(vm.state.receipt)
            assertTrue(codes.isEmpty())
        }
    }

    /** A pending request locks input and completion preserves exactly the server's receipt. */
    @Test
    fun `normalizes input and prevents duplicate submissions before and after success`() {
        val response = CompletableDeferred<RedeemedVoucher>()
        val vm = createViewModel { response.await() }
        vm.updateCode("  abcd-2345\n")
        vm.redeem()
        vm.redeem()
        vm.updateCode("WXYZ-6789")
        vm.redeemAnother()
        idle()

        assertTrue(vm.state.isSubmitting)
        assertEquals("ABCD-2345", vm.state.code)
        assertEquals(listOf("ABCD-2345"), codes)
        assertNull(vm.state.receipt)

        val receipt = dummyRedeemedVoucher.copy(name = "Individueller Gutschein", minutes = 125)
        response.complete(receipt)
        idle()
        assertEquals(receipt, vm.state.receipt)
        assertFalse(vm.state.isSubmitting)
        assertNull(vm.state.error)

        vm.redeem()
        vm.updateCode("WXYZ-6789")
        idle()
        assertEquals(receipt, vm.state.receipt)
        assertEquals(1, codes.size)

        vm.redeemAnother()
        assertEquals(VoucherUiState(), vm.state)
        assertEquals(1, codes.size)
        vm.updateCode("WXYZ-6789")
        vm.redeem()
        idle()
        assertEquals(listOf("ABCD-2345", "WXYZ-6789"), codes)
    }

    /** Known rejections have distinct explanations and keep the submitted code for correction. */
    @Test
    fun `explains registration syntax and unavailable voucher rejections`() {
        val expected = mapOf(
            VoucherRedemptionException.Reason.MISSING_USER to
                UiText.string(R.string.voucher_error_missing_user),
            VoucherRedemptionException.Reason.INVALID_REQUEST to
                UiText.string(R.string.voucher_error_invalid_request),
            VoucherRedemptionException.Reason.NOT_REDEEMABLE to
                UiText.string(R.string.voucher_error_not_redeemable)
        )
        expected.forEach { (reason, message) ->
            val vm = createViewModel { throw VoucherRedemptionException(reason) }
            vm.updateCode("ABCD-2345")
            vm.redeem()
            idle()

            assertEquals(message, vm.state.error)
            assertEquals("ABCD-2345", vm.state.code)
            assertNull(vm.state.receipt)
            assertFalse(vm.state.isSubmitting)
            vm.updateCode("WXYZ-6789")
            assertNull(vm.state.error)
        }
        assertEquals(3, codes.size)
    }

    /** A lost response is uncertain and is only retried after another explicit user action. */
    @Test
    fun `connection failure never claims certain failure or retries automatically`() {
        var offline = true
        val vm = createViewModel {
            if (offline) throw IOException("Simulated lost response")
            dummyRedeemedVoucher
        }
        vm.updateCode("ABCD-2345")
        vm.redeem()
        idle()

        assertEquals(UiText.string(R.string.voucher_error_unconfirmed), vm.state.error)
        assertEquals("ABCD-2345", vm.state.code)
        assertFalse(vm.state.isSubmitting)
        assertNull(vm.state.receipt)
        offline = false
        idle()
        assertEquals(1, codes.size)

        vm.redeem()
        idle()
        assertEquals(2, codes.size)
        assertEquals(dummyRedeemedVoucher, vm.state.receipt)
        assertNull(vm.state.error)
    }

    /** Clearing the destination propagates coroutine cancellation without manufacturing a rejection. */
    @Test
    fun `cancellation reaches the request without a success failure message or retry`() {
        val pending = CompletableDeferred<RedeemedVoucher>()
        var cancelled = false
        val vm = createViewModel {
            try {
                pending.await()
            } catch (error: CancellationException) {
                cancelled = true
                throw error
            }
        }
        vm.updateCode("ABCD-2345")
        vm.redeem()
        idle()
        assertTrue(vm.state.isSubmitting)

        store.clear()
        idle()
        assertTrue(cancelled)
        assertFalse(vm.state.isSubmitting)
        assertNull(vm.state.receipt)
        assertNull(vm.state.error)
        assertEquals(1, codes.size)
    }
}
