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

package media.valo.tower_android.ui.routes.login

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import media.valo.tower_android.R
import media.valo.tower_android.data.local.preferences.profile.DummyProfileDataSource
import media.valo.tower_android.data.local.preferences.profile.ProfileRepository
import media.valo.tower_android.data.local.preferences.settings.DummySettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.remote.newsletter.DummyNewsletterDataSource
import media.valo.tower_android.data.remote.newsletter.NewsletterRepository
import media.valo.tower_android.ui.elements.Logo
import media.valo.tower_android.ui.routes.loading.LoadingScreen
import media.valo.tower_android.utils.CoroutineScopeModule

//
//  SignupForm.kt
//  Tower_Android
//

/**
 * A form for entering name and e-mail, shown to the user when first opening the app.
 *
 * @param modifier      Modifier for this element.
 * @param navController Used to navigate to the loading screen when the user submits the information.
 * @param viewModel     SignupFormViewModel dependency.
 */
@Composable
fun SignupForm(
    modifier: Modifier = Modifier,
    navController: NavController,
    viewModel: SignupFormViewModel = hiltViewModel(checkNotNull(LocalViewModelStoreOwner.current) {
                "No ViewModelStoreOwner was provided via LocalViewModelStoreOwner"
            }, null)
) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var isLoading by remember { mutableStateOf(false) }
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }

    var wantsNewsletter by rememberSaveable { mutableStateOf(false) }
    var isSigningUp by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()

        viewModel.markNewsAsSeen()
    }

    if (!isSigningUp) {
        Column(
            modifier = modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                stringResource(R.string.signup_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(8.dp)
            )
            Text(
                stringResource(R.string.signup_intro),
                modifier = Modifier.padding(8.dp)
            )
            Row(modifier = Modifier.padding(8.dp)) {
                OutlinedTextField(
                    value = firstName,
                    onValueChange = { firstName = it },
                    label = { Text(stringResource(R.string.field_first_name)) },
                    placeholder = { Text(stringResource(R.string.field_required)) },
                    singleLine = true,
                    enabled = !isLoading,
                    modifier = Modifier
                        .fillMaxWidth(.5f)
                        .focusRequester(focusRequester)
                )
                Spacer(Modifier.width(6.dp))
                OutlinedTextField(
                    value = lastName,
                    onValueChange = { lastName = it },
                    label = { Text(stringResource(R.string.field_last_name)) },
                    placeholder = { Text(stringResource(R.string.field_optional)) },
                    singleLine = true,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text(stringResource(R.string.field_email)) },
                placeholder = { Text(stringResource(R.string.field_required)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier
                    .padding(8.dp)
                    .fillMaxWidth()
            )
            Row(
                modifier = Modifier.padding(8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = wantsNewsletter && email.isNotEmpty(),
                    onCheckedChange = { wantsNewsletter = !wantsNewsletter },
                    modifier = Modifier,
                    enabled = email.isNotEmpty()
                )
                Text(
                    text = stringResource(R.string.signup_newsletter),
                    modifier = Modifier
                )
            }
            ExtendedFloatingActionButton(
                onClick = {
                    if (firstName.isBlank() || email.isBlank() || isLoading) return@ExtendedFloatingActionButton

                    scope.launch {
                        isLoading = true
                        isSigningUp = true
                        viewModel.setFirstName(firstName)
                        viewModel.setLastName(lastName)
                        viewModel.setEmail(email)

                        val signupJob = viewModel.appScope.launch { viewModel.submitSignup(wantsNewsletter) }
                        signupJob.join()

                        navController.navigate(route = LoadingScreen)
                    }
                },
                modifier = Modifier.padding(8.dp)
            ) {
                Text(stringResource(R.string.signup_submit))
            }
        }
    } else {
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Logo(modifier = Modifier.padding(8.dp))
            CircularProgressIndicator(modifier = Modifier.padding(8.dp))
        }
    }
}

/**
 * Preview for SignupForm.
 */
@Preview(showBackground = true, locale = "de-rDE")
@Composable
@SuppressLint("ViewModelConstructorInComposable")
fun SignupFormPreview() {
    val previewScope = CoroutineScopeModule().provideCoroutineScope()
    SignupForm(
        navController = rememberNavController(),
        viewModel = SignupFormViewModel(
            ProfileRepository(DummyProfileDataSource()),
            NewsletterRepository(DummyNewsletterDataSource()),
            SettingsRepository(DummySettingsDataSource()),
            previewScope
        )
    )
}
