/******************************************************************************
 * Copyright (c) 2025-2026 valo.media GmbH                                    *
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

package media.valo.tower_android.ui.routes.contact

//
//  AboutScreen.kt
//  Tower_Android
//

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import kotlinx.serialization.Serializable
import media.valo.tower_android.R

/**
 * Object for the navigation destination for the contact screen.
 */
@Serializable
object ContactScreen

/**
 * Screen with detailed information about the Tower service and possibilities to contact the support.
 *
 * @param modifier  `Modifier` for this element.
 */
@Composable
fun ContactScreen(
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val mailLabel = stringResource(R.string.contact_mail_label)
    val phoneLabel = stringResource(R.string.contact_phone_label)
    val webLabel = stringResource(R.string.contact_web_label)
    val sourceLabel = stringResource(R.string.contact_source_label)

    Column(
        modifier = modifier.verticalScroll(scrollState).padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            style = MaterialTheme.typography.titleLarge,
            text = stringResource(R.string.contact_title),
            modifier = Modifier.padding(8.dp)
        )
        Column(
            horizontalAlignment = AbsoluteAlignment.Left
        ){
            Text(
                text = stringResource(R.string.contact_intro),
                modifier = Modifier.padding(8.dp)
            )
            Text(
                text = buildAnnotatedString {
                    append(mailLabel)
                    append(" ")
                    withLink(
                        LinkAnnotation.Url(
                            "mailto:feedback@tower-assist.de",
                            TextLinkStyles(
                                style = SpanStyle(
                                    color = Color.Blue,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) { append("feedback@tower-assist.de") }
                },
                modifier = Modifier.padding(8.dp)
            )
            Text(
                text = buildAnnotatedString {
                    append(phoneLabel)
                    append(" ")
                    withLink(
                        LinkAnnotation.Url(
                            "tel:+491735331781",
                            TextLinkStyles(
                                style = SpanStyle(
                                    color = Color.Blue,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) { append("+49 173 5331781") }
                },
                modifier = Modifier.padding(8.dp)
            )
            Text(
                text = buildAnnotatedString {
                    append(webLabel)
                    append(" ")
                    withLink(
                        LinkAnnotation.Url(
                            "https://tower-assist.de/",
                            TextLinkStyles(
                                style = SpanStyle(
                                    color = Color.Blue,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) { append("tower-assist.de") }
                },
                modifier = Modifier.padding(8.dp)
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            Text(
                text = stringResource(R.string.contact_provider),
                modifier = Modifier.padding(8.dp)
            )
            Text(
                text = buildAnnotatedString {
                    withLink(
                        LinkAnnotation.Url(
                            "https://maps.app.goo.gl/YS8c7hXJcEtqueTu5",
                            TextLinkStyles(
                                style = SpanStyle(
                                    color = Color.Blue,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) {
                        append("Tower Assist GmbH\n")
                        append("Universitätsplatz 12\n")
                        append("34127 Kassel")
                    }
                },
                modifier = Modifier.padding(8.dp)
            )
            Text(
                text = buildAnnotatedString {
                    append(sourceLabel)
                    append(" ")
                    withLink(
                        LinkAnnotation.Url(
                            "https://github.com/valomedia/tower-android/",
                            TextLinkStyles(
                                style = SpanStyle(
                                    color = Color.Blue,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) { append("github.com/valomedia/tower-android") }
                },
                modifier = Modifier.padding(8.dp)
            )
        }
    }
}
