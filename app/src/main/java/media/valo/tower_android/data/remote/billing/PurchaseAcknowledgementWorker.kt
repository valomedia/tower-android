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

package media.valo.tower_android.data.remote.billing

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.android.billingclient.api.BillingClient.BillingResponseCode
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

@HiltWorker
internal class PurchaseAcknowledgementWorker internal constructor(
    context: Context,
    parameters: WorkerParameters,
    private val acknowledge: suspend (String) -> Unit
) : CoroutineWorker(context, parameters) {

    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted parameters: WorkerParameters,
        source: PlayBillingDataSource
    ) : this(context, parameters, source::acknowledgePurchase)

    override suspend fun doWork(): Result {
        val purchaseToken = inputData.getString(PURCHASE_TOKEN_KEY)
            ?.takeIf { it.isNotBlank() }
            ?: return Result.failure()
        return try {
            acknowledge(purchaseToken)
            Result.success()
        } catch (e: TimeoutCancellationException) {
            // A store-operation timeout is retryable, but worker cancellation is not swallowed.
            currentCoroutineContext().ensureActive()
            Result.retry()
        } catch (e: CancellationException) {
            throw e
        } catch (e: BillingException) {
            currentCoroutineContext().ensureActive()
            when (e.responseCode) {
                BillingResponseCode.DEVELOPER_ERROR,
                BillingResponseCode.FEATURE_NOT_SUPPORTED -> Result.failure()
                else -> Result.retry()
            }
        }
    }
}
