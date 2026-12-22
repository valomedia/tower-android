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

package media.valo.tower_android.utils

//
//  UiText.kt
//  Tower_Android
//

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/**
 * A user-facing message that is resolved against the current locale only when it is presented.
 *
 * Models, view models, and data sources hold a [UiText] instead of a `String`,
 * so that a message created in one locale is still shown in the locale in effect
 * at the time it is displayed.
 * Two messages are equal if they refer to the same resource with the same arguments,
 * which keeps deduplication and clearing by value working for errors.
 *
 * Arguments are formatted by the resource, so dynamic values never need to be concatenated
 * into a sentence.
 * An argument may itself be a [UiText],
 * in which case it is resolved before it is formatted into the message.
 */
sealed interface UiText {

    /**
     * Resolve this message against the resources of [context].
     *
     * @param context   The context whose configuration decides the language of the result.
     * @return          The formatted message.
     */
    fun asString(context: Context): String

    /**
     * A message backed by a string resource.
     *
     * @property resId  The string resource.
     * @property args   The format arguments of the resource, in order.
     */
    data class StringResource(
        @param:StringRes val resId: Int,
        val args: List<Any> = emptyList()
    ) : UiText {

        override fun asString(context: Context): String =
            context.getString(resId, *args.resolved(context))

    }

    /**
     * A message backed by a plurals resource.
     *
     * @property resId      The plurals resource.
     * @property quantity   The quantity that selects the plural form.
     * @property args       The format arguments of the resource, in order.
     *                      The quantity is not added to them automatically.
     */
    data class PluralResource(
        @param:PluralsRes val resId: Int,
        val quantity: Int,
        val args: List<Any> = emptyList()
    ) : UiText {

        override fun asString(context: Context): String =
            context.resources.getQuantityString(resId, quantity, *args.resolved(context))

    }

    companion object {

        /**
         * Create a message backed by a string resource.
         *
         * @param resId The string resource.
         * @param args  The format arguments of the resource, in order.
         */
        fun string(@StringRes resId: Int, vararg args: Any): UiText =
            StringResource(resId, args.toList())

        /**
         * Create a message backed by a plurals resource.
         *
         * @param resId     The plurals resource.
         * @param quantity  The quantity that selects the plural form.
         * @param args      The format arguments of the resource, in order.
         *                  Pass the quantity again if the text shows it.
         */
        fun plural(@PluralsRes resId: Int, quantity: Int, vararg args: Any): UiText =
            PluralResource(resId, quantity, args.toList())

    }

}

/**
 * Resolve this message in composition.
 * The result follows changes of the configuration, such as a new app language.
 */
@Composable
@ReadOnlyComposable
fun UiText.asString(): String {
    // Reading the configuration subscribes this composition to locale changes.
    LocalConfiguration.current
    return asString(LocalContext.current)
}

private fun List<Any>.resolved(context: Context): Array<Any> =
    map { if (it is UiText) it.asString(context) else it }.toTypedArray()
