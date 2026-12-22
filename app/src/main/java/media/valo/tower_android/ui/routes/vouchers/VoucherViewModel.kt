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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import media.valo.tower_android.R
import media.valo.tower_android.data.remote.tower.TowerRepository
import media.valo.tower_android.data.remote.tower.VoucherRedemptionException
import media.valo.tower_android.model.RedeemedVoucher
import media.valo.tower_android.utils.UiText
import java.util.Locale
import javax.inject.Inject

private val voucherCodePattern = Regex("[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}")

/** A well-formed code shown as the example of the expected format. */
internal const val VOUCHER_CODE_EXAMPLE = "ABCD-2345"

/**
 * Presentation of one redemption attempt, not an active-voucher list.
 *
 * @property code Entered code, retained on errors and normalized on submission.
 * @property isSubmitting Whether a request is in flight, disabling edits and duplicate submissions.
 * @property receipt Server-confirmed success, retained until explicitly reset.
 * @property error User-facing validation, rejection, or unconfirmed-outcome explanation,
 * resolved when it is presented.
 */
data class VoucherUiState(
    val code: String = "",
    val isSubmitting: Boolean = false,
    val receipt: RedeemedVoucher? = null,
    val error: UiText? = null
)

/**
 * Explicit, single-flight voucher redemption retained across configuration changes.
 * No request runs on creation, recomposition, or foregrounding.
 * Requests belong to the destination's ViewModel scope and are never automatically retried.
 */
@HiltViewModel
class VoucherViewModel @Inject constructor(
    private val towerRepository: TowerRepository
) : ViewModel() {
    /** The editable form or the most recent server-confirmed receipt. */
    var state by mutableStateOf(VoucherUiState())
        private set

    /** Update the input and clear its previous error while the form is editable. */
    fun updateCode(code: String) {
        if (state.isSubmitting || state.receipt != null) return
        state = state.copy(code = code, error = null)
    }

    /**
     * Validate and redeem the entered code on an explicit button or keyboard action.
     * Known rejections preserve input for correction.
     * Other failures explain that the backend may already have redeemed the voucher.
     */
    fun redeem() {
        if (state.isSubmitting || state.receipt != null) return
        val code = state.code.trim().uppercase(Locale.ROOT)
        if (!voucherCodePattern.matches(code)) {
            state = state.copy(
                error = UiText.string(R.string.voucher_error_format, VOUCHER_CODE_EXAMPLE)
            )
            return
        }
        state = state.copy(code = code, isSubmitting = true, error = null)
        viewModelScope.launch {
            try {
                val receipt = towerRepository.redeemVoucher(code)
                state = state.copy(receipt = receipt)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: VoucherRedemptionException) {
                state = state.copy(error = UiText.string(when (error.reason) {
                    VoucherRedemptionException.Reason.MISSING_USER ->
                        R.string.voucher_error_missing_user
                    VoucherRedemptionException.Reason.INVALID_REQUEST ->
                        R.string.voucher_error_invalid_request
                    VoucherRedemptionException.Reason.NOT_REDEEMABLE ->
                        R.string.voucher_error_not_redeemable
                }))
            } catch (_: Exception) {
                // A lost response does not prove redemption failed; never replay automatically.
                state = state.copy(error = UiText.string(R.string.voucher_error_unconfirmed))
            } finally {
                state = state.copy(isSubmitting = false)
            }
        }
    }

    /** Dismiss a successful receipt and open an empty form for another voucher. */
    fun redeemAnother() {
        if (state.isSubmitting || state.receipt == null) return
        state = VoucherUiState()
    }
}
