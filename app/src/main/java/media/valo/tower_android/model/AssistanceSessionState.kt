/******************************************************************************
 * Copyright (c) 2024-2026 valo.media GmbH                                    *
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

import androidx.annotation.StringRes
import media.valo.tower_android.R
import media.valo.tower_android.utils.UiText

//
//  AssistanceSessionState.kt
//  Tower_Android
//

/**
 * An enum representing the lifecycle of an assistance session.
 *
 * The user-facing wording lives in string resources, so that the name of a case stays the same in
 * every language.
 *
 * @property labelRes   The string resource describing the state to the user.
 */
enum class AssistanceSessionState(@param:StringRes val labelRes: Int) {

    INITIALIZING(R.string.call_state_initializing),

    WAITING(R.string.call_state_waiting),

    CONNECTING(R.string.call_state_connecting),

    CONNECTED(R.string.call_state_connected),

    DISCONNECTED(R.string.call_state_disconnected);

    /**
     * The user-facing description of the state, resolved when it is presented.
     */
    val label: UiText get() = UiText.string(labelRes)

}

/**
 * The user-visible assistance session status.
 *
 * @property state          The lifecycle state of the assistance session.
 * @property queuePosition  The zero-indexed queue position, if the backend has reported it.
 */
class AssistanceSessionStatus private constructor(
    val state: AssistanceSessionState,
    val queuePosition: Int?
) {

    /**
     * The user-facing status message for the current assistance session.
     */
    val displayText: UiText
        get() = state.toDisplayText(queuePosition)

    companion object {

        /**
         * Creates a status for a state that does not include queue information.
         */
        fun of(state: AssistanceSessionState): AssistanceSessionStatus =
            AssistanceSessionStatus(state, null)

        /**
         * Creates a waiting status with the reported queue position, if known.
         */
        fun waiting(queuePosition: Int? = null): AssistanceSessionStatus =
            AssistanceSessionStatus(AssistanceSessionState.WAITING, queuePosition)

    }

}

/**
 * Returns the user-facing status message for the current assistance session.
 *
 * @param queuePosition The zero-indexed queue position, if the backend has reported it.
 */
fun AssistanceSessionState.toDisplayText(queuePosition: Int?): UiText =
    when {
        this != AssistanceSessionState.WAITING || queuePosition == null -> label
        queuePosition == 0 -> UiText.string(R.string.call_queue_next)
        else -> UiText.plural(R.plurals.call_queue_ahead, queuePosition, queuePosition)
    }
