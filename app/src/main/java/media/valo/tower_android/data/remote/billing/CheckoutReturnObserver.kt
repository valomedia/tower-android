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

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.android.billingclient.api.ProxyBillingActivity
import java.lang.ref.WeakReference

internal fun interface CheckoutReturnObserver {
    /** Arm before launch; the returned function stops observation without retaining the host. */
    fun observe(host: Activity, onReturned: () -> Unit): () -> Unit
}

/**
 * Billing 9 starts ProxyBillingActivity, which finishes after the Play checkout result.
 * Host resume alone is insufficient (multi-window and configuration changes can resume it early).
 * Keep this SDK-specific observation here and covered when upgrading Billing.
 */
internal class AndroidCheckoutReturnObserver : CheckoutReturnObserver {
    override fun observe(host: Activity, onReturned: () -> Unit): () -> Unit {
        val application = host.application
        var checkout = WeakReference<ProxyBillingActivity>(null)
        var completed = false
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                if (!completed && activity is ProxyBillingActivity) checkout = WeakReference(activity)
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (!completed && checkout.get() === activity &&
                    activity.isFinishing && !activity.isChangingConfigurations
                ) {
                    completed = true
                    application.unregisterActivityLifecycleCallbacks(this)
                    onReturned()
                }
            }

            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        }
        application.registerActivityLifecycleCallbacks(callbacks)
        return {
            completed = true
            application.unregisterActivityLifecycleCallbacks(callbacks)
        }
    }
}
