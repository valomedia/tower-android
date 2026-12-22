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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import media.valo.tower_android.R

//
//  Gender.kt
//  Tower_Android
//

/**
 * An `enum` representing the gender of a person as either male, female, or other.
 *
 * The serial and case names are contracts with the backend and the stored profile,
 * so the user-facing wording lives in string resources instead of in [toString].
 *
 * @property labelRes   The string resource naming the case to the user.
 */
@Serializable
enum class Gender(@param:StringRes val labelRes: Int) {

    @SerialName("M")
    MALE(R.string.gender_male),

    @SerialName("F")
    FEMALE(R.string.gender_female),

    @SerialName("X")
    OTHER(R.string.gender_other)

}
