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

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.android.billingclient.api.BillingClient.BillingResponseCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
class PurchaseAcknowledgementWorkerRobolectricTest {

    @Test
    fun `successful acknowledgement uses persisted token and completes`() = runBlocking {
        val acknowledged = mutableListOf<String>()
        val worker = worker { acknowledged += it }

        assertEquals(Result.success(), worker.doWork())
        assertEquals(listOf(TOKEN), acknowledged)
        assertFalse(ShadowLog.getLogs().any { it.msg.contains(TOKEN) })
    }

    @Test
    fun `transient and unclassified billing failures retry without logging store details`() = runBlocking {
        for (code in listOf(
            null,
            BillingResponseCode.SERVICE_DISCONNECTED,
            BillingResponseCode.SERVICE_UNAVAILABLE,
            BillingResponseCode.NETWORK_ERROR,
            BillingResponseCode.ERROR,
            BillingResponseCode.BILLING_UNAVAILABLE,
            BillingResponseCode.ITEM_NOT_OWNED
        )) {
            val worker = worker { throw BillingException(TOKEN, responseCode = code) }
            assertEquals("Response code $code", Result.retry(), worker.doWork())
        }
        assertFalse(ShadowLog.getLogs().any { it.msg.contains(TOKEN) })
    }

    @Test
    fun `permanent implementation errors fail`() = runBlocking {
        for (code in listOf(BillingResponseCode.DEVELOPER_ERROR, BillingResponseCode.FEATURE_NOT_SUPPORTED)) {
            val worker = worker { throw BillingException("Store refused operation", responseCode = code) }
            assertEquals(Result.failure(), worker.doWork())
        }
    }

    @Test
    fun `operation timeout retries while worker is still active`() = runBlocking {
        val worker = worker { withTimeout(1) { awaitCancellation() } }
        assertEquals(Result.retry(), worker.doWork())
    }

    @Test
    fun `missing and blank input fail without contacting billing`() = runBlocking {
        for (input in listOf(Data.EMPTY, workDataOf(PURCHASE_TOKEN_KEY to ""), workDataOf(PURCHASE_TOKEN_KEY to " "))) {
            var called = false
            val worker = worker(input) { called = true }
            assertEquals(Result.failure(), worker.doWork())
            assertFalse(called)
        }
    }

    @Test
    fun `cancellation is propagated rather than converted into a result`() = runBlocking {
        val cancellation = CancellationException("Worker stopped")
        val worker = worker { throw cancellation }
        try {
            worker.doWork()
            fail("Cancellation must propagate")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
    }

    @Test
    fun `stopping in flight acknowledgement does not return retry or success`() = runBlocking {
        var result: Result? = null
        val worker = worker { awaitCancellation() }
        val job = launch(start = CoroutineStart.UNDISPATCHED) { result = worker.doWork() }

        job.cancelAndJoin()

        assertNull(result)
    }

    @Test
    fun `timeout of worker scope is cancellation not a store timeout`() = runBlocking {
        val worker = worker { awaitCancellation() }
        try {
            withTimeout(1) { worker.doWork() }
            fail("Worker timeout must propagate")
        } catch (_: TimeoutCancellationException) {
            // Only a timeout nested inside an active worker may become Result.retry().
        }
    }

    private fun worker(
        input: Data = workDataOf(PURCHASE_TOKEN_KEY to TOKEN),
        acknowledge: suspend (String) -> Unit
    ): PurchaseAcknowledgementWorker {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return TestListenableWorkerBuilder<PurchaseAcknowledgementWorker>(context, inputData = input)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ): ListenableWorker? = if (workerClassName == PurchaseAcknowledgementWorker::class.java.name) {
                    PurchaseAcknowledgementWorker(appContext, workerParameters, acknowledge)
                } else {
                    null
                }
            })
            .build()
    }

    private companion object {
        const val TOKEN = "worker-private-purchase-token"
    }
}
