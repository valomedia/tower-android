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
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import media.valo.tower_android.FakeBillingDataSource
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.FakeTrialClock
import media.valo.tower_android.data.local.preferences.settings.SettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.local.preferences.settings.TrialRecord
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TRIAL_DURATION_MILLIS
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TrialExpiryViewModelRobolectricTest {
    private val appScope = CoroutineScope(Dispatchers.Unconfined)
    private val store = ViewModelStore()
    private val clock = FakeTrialClock(NOW)
    private val billing = FakeBillingDataSource()

    @After
    fun tearDown() {
        store.clear()
        appScope.cancel()
    }

    private fun viewModel(
        settings: SettingsDataSource = FakeSettingsDataSource(isFreshInstall = false)
    ) = TrialExpiryViewModel(SettingsRepository(settings, clock), BillingRepository(billing), appScope)
        .also { store.put("expiry", it) }

    @Test
    fun `untracked upgrades get a dismissible reminder and fresh installs do not`() = runBlocking {
        assertTrue(viewModel().showNotice.first())
        assertFalse(viewModel(FakeSettingsDataSource()).showNotice.first())
    }

    @Test
    fun `expiry is emitted without needing another call or preference write`() = runBlocking {
        val vm = viewModel(FakeSettingsDataSource(trialStartedAt = NOW))
        val emissions = mutableListOf<Boolean>()
        val collector = appScope.launch { vm.showNotice.collect { emissions += it } }
        assertFalse(emissions.last())

        clock.advanceTo(NOW + TRIAL_DURATION_MILLIS)

        assertTrue(emissions.last())
        collector.cancel()
    }

    @Test
    fun `paid suspended pending unknown processing and failed ownership never show a paywall`() = runBlocking {
        val vm = viewModel()
        val states = listOf(
            BillingState(ownedTier = SubscriptionTier.MINI, isReady = true),
            BillingState(hasActiveSubscription = true, isReady = true),
            BillingState(hasSuspendedSubscription = true, isReady = true),
            BillingState(hasPendingPurchase = true, isReady = true),
            BillingState(isReady = false),
            BillingState(isReady = true, isProcessing = true),
            BillingState(isReady = true, error = "Offline")
        )
        for (state in states) {
            billing.setState(state)
            assertFalse(state.toString(), vm.showNotice.first())
        }
        billing.setState(BillingState(isReady = true))
        assertTrue(vm.showNotice.first())
    }

    @Test
    fun `free choice persists across recreation without changing paid ownership`() = runBlocking {
        val settings = FakeSettingsDataSource(isFreshInstall = false)
        val vm = viewModel(settings)
        assertTrue(vm.showNotice.first())

        vm.dismissNotice()
        assertFalse(vm.showNotice.first())
        assertFalse(viewModel(settings).showNotice.first())
        assertTrue(SettingsRepository(settings, clock).trialExpiryNoticeSeenFlow.first())
        assertEquals(emptyList<SubscriptionTier>(), billing.launchedTiers)
    }

    @Test
    fun `unwritable settings still dismiss reminder for this session`() = runBlocking {
        val fake = FakeSettingsDataSource(isFreshInstall = false)
        val settings = object : SettingsDataSource by fake {
            override suspend fun setTrialExpiryNoticeSeen(seen: Boolean?) {
                throw IOException("Unavailable")
            }
        }
        val vm = viewModel(settings)
        assertTrue(vm.showNotice.first())
        vm.dismissNotice()
        assertFalse(vm.showNotice.first())
    }

    @Test
    fun `storage read failure omits reminder rather than preventing navigation`() = runBlocking {
        val fake = FakeSettingsDataSource(isFreshInstall = false)
        val settings = object : SettingsDataSource by fake {
            override val trialRecordFlow = flow<TrialRecord> { throw IOException("Unavailable") }
        }
        assertFalse(viewModel(settings).showNotice.first())
    }

    @Test
    fun `every app foreground refreshes purchases without requiring pricing`() {
        val vm = viewModel()
        vm.onForeground()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, billing.refreshCount)
        vm.onForeground()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, billing.refreshCount)
    }
}

private const val NOW = 1_700_000_000_000L
