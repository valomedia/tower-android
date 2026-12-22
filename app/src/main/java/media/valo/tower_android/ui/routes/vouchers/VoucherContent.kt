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

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import media.valo.tower_android.R
import media.valo.tower_android.model.dummyRedeemedVoucher
import media.valo.tower_android.ui.theme.TowerTheme
import media.valo.tower_android.utils.asString
import java.util.Date

/**
 * Accessible code entry and a persistent receipt using the device's local date/time format.
 * The containing screen owns scrolling and keyboard insets.
 * All submission paths use [onRedeem]; state ownership and duplicate prevention stay with the caller.
 * [VoucherUiState.receipt] describes only the just-confirmed redemption, not current entitlement.
 */
@OptIn(kotlin.time.ExperimentalTime::class)
@Composable
internal fun VoucherContent(
    state: VoucherUiState,
    onCodeChange: (String) -> Unit,
    onRedeem: () -> Unit,
    onRedeemAnother: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val submit = {
        focusManager.clearFocus()
        onRedeem()
    }
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            stringResource(R.string.voucher_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() }
        )
        val receipt = state.receipt
        if (receipt != null) {
            val context = LocalContext.current
            val expiry = Date(receipt.validUntil.toEpochMilliseconds())
            val date = DateFormat.getDateFormat(context).format(expiry)
            val time = DateFormat.getTimeFormat(context).format(expiry)
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                }
            ) {
                Text(stringResource(R.string.voucher_redeemed))
                Text(receipt.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    pluralStringResource(
                        R.plurals.voucher_balance,
                        // Plural rules only need to tell one from many, so saturating is safe.
                        receipt.minutes.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
                        receipt.minutes
                    )
                )
                Text(stringResource(R.string.voucher_valid_until, date, time))
            }
            Button(onClick = onRedeemAnother) {
                Text(stringResource(R.string.voucher_redeem_another))
            }
        } else {
            OutlinedTextField(
                value = state.code,
                onValueChange = onCodeChange,
                label = { Text(stringResource(R.string.voucher_code_label)) },
                placeholder = { Text(VOUCHER_CODE_EXAMPLE) },
                singleLine = true,
                enabled = !state.isSubmitting,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = {
                    if (!state.isSubmitting && state.code.isNotBlank()) submit()
                }),
                modifier = Modifier.fillMaxWidth()
            )
            state.error?.let { error ->
                Text(
                    error.asString(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            if (state.isSubmitting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    stringResource(R.string.voucher_submitting),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            Button(
                onClick = submit,
                enabled = !state.isSubmitting && state.code.isNotBlank()
            ) {
                Text(stringResource(R.string.voucher_redeem))
            }
        }
    }
}

@Preview(showBackground = true, locale = "de-rDE")
@Composable
private fun VoucherFormPreview() {
    TowerTheme {
        VoucherContent(VoucherUiState(), {}, {}, {})
    }
}

@Preview(showBackground = true, locale = "de-rDE")
@Composable
private fun VoucherReceiptPreview() {
    TowerTheme {
        VoucherContent(VoucherUiState(receipt = dummyRedeemedVoucher), {}, {}, {})
    }
}
