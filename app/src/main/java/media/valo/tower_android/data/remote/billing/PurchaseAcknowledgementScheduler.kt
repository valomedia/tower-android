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
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

internal fun interface PurchaseAcknowledgementScheduler {
    /** Returns only once the acknowledgement has been durably scheduled. */
    suspend fun enqueue(purchaseToken: String)
}

@Singleton
internal class WorkManagerPurchaseAcknowledgementScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) : PurchaseAcknowledgementScheduler {

    // Resolving WorkManager during injection would re-enter the application's Hilt worker factory.
    private val workManager by lazy { WorkManager.getInstance(context) }

    override suspend fun enqueue(purchaseToken: String) {
        require(purchaseToken.isNotBlank()) { "A purchase token is required." }
        val request = OneTimeWorkRequestBuilder<PurchaseAcknowledgementWorker>()
            .setInputData(workDataOf(PURCHASE_TOKEN_KEY to purchaseToken))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(
            acknowledgementWorkName(purchaseToken),
            ExistingWorkPolicy.KEEP,
            request
        ).await()
    }
}

// Keep this key stable: pending requests must remain readable after app updates.
internal const val PURCHASE_TOKEN_KEY = "purchaseToken"

/** Work names may appear in diagnostics; only the private input data contains the token. */
internal fun acknowledgementWorkName(purchaseToken: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(purchaseToken.toByteArray(Charsets.UTF_8))
    return "purchase-acknowledgement-" + digest.joinToString("") { "%02x".format(it) }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PurchaseAcknowledgementModule {
    @Binds
    abstract fun bindScheduler(
        scheduler: WorkManagerPurchaseAcknowledgementScheduler
    ): PurchaseAcknowledgementScheduler
}
