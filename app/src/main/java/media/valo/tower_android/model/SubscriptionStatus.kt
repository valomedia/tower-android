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

package media.valo.tower_android.model

//
//  SubscriptionStatus.kt
//  Tower_Android
//

/**
 * How many full 24-hour days the free trial lasts after the first connected call.
 */
const val TRIAL_DURATION_DAYS = 10

/**
 * Where the user stands with regard to a subscription.
 *
 * This compatibility status describes the local trial, not a paid entitlement.
 * It is informational and must never be used to gate calls.
 *
 * @param label The German label the menu shows next to the subscription item, or `null` when
 *              there is nothing to say. Unlike the other enums in this package this is not
 *              `toString()`, so that `NONE` does not print as an empty string in logs and test
 *              failures.
 */
enum class SubscriptionStatus(val label: String?) {

    /**
     * The user has not made a call yet, so nothing has started for them.
     *
     * There is no label, because there is nothing to say before the first call.
     */
    NONE(label = null),

    /**
     * The free trial is still running.
     */
    TRIAL(label = "Testphase"),

    /**
     * The trial has ended, or this is an upgrade without a recorded trial.
     */
    EXPIRED(label = "Testphase abgelaufen")

}
