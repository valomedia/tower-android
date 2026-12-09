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
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.WorkInfo
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.model.WorkSpec
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.util.UUID
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
@Suppress("RestrictedApi")
class PurchaseAcknowledgementSchedulerRobolectricTest {
    private lateinit var context: Context
    private lateinit var scheduler: WorkManagerPurchaseAcknowledgementScheduler
    private lateinit var workManager: WorkManagerImpl
    private lateinit var taskExecutor: QueuedExecutor
    private var acknowledge: suspend (String) -> Unit = {}

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerImpl.setDelegate(null)
        // Construction must not try to initialize WorkManager before Hilt finishes injection.
        scheduler = WorkManagerPurchaseAcknowledgementScheduler(context)
        taskExecutor = QueuedExecutor()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(taskExecutor)
                .setWorkerCoroutineContext(Dispatchers.Unconfined)
                .setWorkerFactory(object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters
                    ): ListenableWorker? = if (workerClassName == PurchaseAcknowledgementWorker::class.java.name) {
                        PurchaseAcknowledgementWorker(appContext, workerParameters) { acknowledge(it) }
                    } else {
                        null
                    }
                })
                .build()
        )
        taskExecutor.drain()
        workManager = WorkManagerImpl.getInstance(context)
    }

    @After
    fun tearDown() {
        taskExecutor.resume()
        WorkManagerTestInitHelper.closeWorkDatabase()
        WorkManagerImpl.setDelegate(null)
    }

    @Test
    fun `same token keeps the original unfinished request across scheduler instances`() {
        enqueue(TOKEN)
        val original = persistedWork(TOKEN)

        enqueue(TOKEN, WorkManagerPurchaseAcknowledgementScheduler(context))

        assertEquals(original.id, persistedWork(TOKEN).id)
        assertEquals(1, workManager.workDatabase.workSpecDao().getAllWorkSpecIds().size)
        assertEquals(WorkInfo.State.ENQUEUED, persistedWork(TOKEN).state)
    }

    @Test
    fun `different tokens have independent work identified only by SHA256`() {
        enqueue(TOKEN)
        enqueue("another-private-purchase")

        assertEquals(
            "purchase-acknowledgement-bfa919b8304614fd670f06cd9458aa62edfe0d47be5e28c973dee1eefc8718bc",
            acknowledgementWorkName(TOKEN)
        )
        assertNotEquals(persistedWork(TOKEN).id, persistedWork("another-private-purchase").id)
        assertFalse(acknowledgementWorkName(TOKEN).contains(TOKEN))
        assertFalse(ShadowLog.getLogs().any { it.msg.contains(TOKEN) })
    }

    @Test
    fun `request persists token network constraint and exponential thirty second backoff`() {
        enqueue(TOKEN)

        val work = persistedWork(TOKEN)
        val restoredInput = Data.fromByteArray(work.input.toByteArray())
        assertEquals(PurchaseAcknowledgementWorker::class.java.name, work.workerClassName)
        assertEquals(TOKEN, restoredInput.getString(PURCHASE_TOKEN_KEY))
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        assertEquals(BackoffPolicy.EXPONENTIAL, work.backoffPolicy)
        assertEquals(30_000L, work.backoffDelayDuration)
        assertEquals(0, work.runAttemptCount)
    }

    @Test
    fun `enqueue suspends until WorkManager has persisted the request`() = runBlocking {
        val pending = async(start = CoroutineStart.UNDISPATCHED) { scheduler.enqueue(TOKEN) }

        assertFalse(pending.isCompleted)
        assertTrue(workManager.workDatabase.workSpecDao().getAllWorkSpecIds().isEmpty())

        taskExecutor.drain()
        pending.await()

        assertEquals(TOKEN, persistedWork(TOKEN).input.getString(PURCHASE_TOKEN_KEY))
    }

    @Test
    fun `WorkManager retries a transient acknowledgement without reopening or refreshing purchases`() {
        var attempts = 0
        acknowledge = { token ->
            assertEquals(TOKEN, token)
            attempts++
            if (attempts == 1) throw BillingException("Vorübergehend nicht erreichbar")
        }
        enqueue(TOKEN)
        val originalId = persistedWork(TOKEN).id
        val driver = requireNotNull(WorkManagerTestInitHelper.getTestDriver(context))
        taskExecutor.resume()

        // TestDriver advances scheduling conditions instead of waiting on real network/backoff time.
        driver.setAllConstraintsMet(UUID.fromString(originalId))
        repeat(10) { shadowOf(Looper.getMainLooper()).idle() }
        if (persistedWork(TOKEN).state == WorkInfo.State.ENQUEUED) {
            assertEquals(1, persistedWork(TOKEN).runAttemptCount)
            driver.setAllConstraintsMet(UUID.fromString(originalId))
            repeat(10) { shadowOf(Looper.getMainLooper()).idle() }
        }

        assertEquals(2, attempts)
        assertEquals(originalId, persistedWork(TOKEN).id)
        assertEquals(WorkInfo.State.SUCCEEDED, persistedWork(TOKEN).state)
    }

    private fun enqueue(
        token: String,
        target: PurchaseAcknowledgementScheduler = scheduler
    ) = runBlocking {
        val pending = async(start = CoroutineStart.UNDISPATCHED) { target.enqueue(token) }
        taskExecutor.drain()
        pending.await()
    }

    private fun persistedWork(token: String): WorkSpec {
        val dao = workManager.workDatabase.workSpecDao()
        val id = dao.getWorkSpecIdAndStatesForName(acknowledgementWorkName(token)).single().id
        return requireNotNull(dao.getWorkSpec(id))
    }

    private class QueuedExecutor : Executor {
        private val tasks = ArrayDeque<Runnable>()
        private var paused = true

        override fun execute(command: Runnable) {
            if (paused) tasks.addLast(command) else command.run()
        }

        fun drain() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }

        fun resume() {
            paused = false
            drain()
        }
    }

    private companion object {
        const val TOKEN = "durable-test-purchase"
    }
}
