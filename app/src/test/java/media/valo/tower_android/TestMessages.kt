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

package media.valo.tower_android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import media.valo.tower_android.utils.UiText

//
//  TestMessages.kt
//  Tower_Android
//

/**
 * The Robolectric qualifier selecting German resources.
 * Suites that assert German wording pin it, rather than relying on the default locale.
 */
const val GERMAN = "de-rDE"

/** The Robolectric qualifier selecting the English resources, which are also the default. */
const val ENGLISH = "en-rUS"

/**
 * Distinct, real messages for tests that need several different errors.
 *
 * A message has to name a string resource, so these borrow the wording of app-controlled errors
 * whose text does not matter to the test using them.
 */
object TestMessages {

    /** A generic failure to reach the store. */
    val offline: UiText = UiText.string(R.string.billing_error_unreachable)

    /** A failed purchase. */
    val purchaseFailed: UiText = UiText.string(R.string.billing_error_item_unavailable)

    /** The first of two errors that replace each other. */
    val first: UiText = UiText.string(R.string.billing_error_wait)

    /** The second of two errors that replace each other. */
    val second: UiText = UiText.string(R.string.billing_error_pending)

    /** A failure of restoring purchases, as thrown by the store adapter. */
    val loadFailed: UiText = UiText.string(R.string.billing_error_no_monthly_plan)

    /** A failure of acknowledging a purchase, as thrown by the store adapter. */
    val acknowledgeFailed: UiText = UiText.string(R.string.billing_error_acknowledgement)

}

/**
 * Resolve this message with the test application's resources,
 * in the locale that the test has configured.
 */
fun UiText.text(): String = asString(ApplicationProvider.getApplicationContext<Context>())
