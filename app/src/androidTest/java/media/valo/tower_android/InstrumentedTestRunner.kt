/*
 * Copyright (c) 2026 valo.media GmbH
 * All rights reserved.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package media.valo.tower_android

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
import dagger.hilt.android.testing.HiltTestApplication

/** Start the real activity with Hilt's per-test application component. */
class InstrumentedTestRunner : AndroidJUnitRunner() {
    /** Replace only the application; activity and navigation remain production code. */
    override fun newApplication(
        classLoader: ClassLoader,
        className: String,
        context: Context
    ): Application = super.newApplication(classLoader, HiltTestApplication::class.java.name, context)
}
