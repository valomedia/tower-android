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

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.rule.GrantPermissionRule
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.ktor.http.HttpStatusCode
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import media.valo.tower_android.data.local.preferences.credentials.CredentialRepository
import media.valo.tower_android.data.local.preferences.profile.ProfileRepository
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.ui.routes.news.newestNewsVersion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises the real activity, navigation, HTTP data sources, serializers, and preference stores.
 * Each scenario scripts all HTTP traffic before launch and retains named review screenshots.
 * Calls, purchases, booking links, and the external app store are deliberately not opened.
 */
@LargeTest
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class TowerAppInstrumentedTest {
    /** Builds a fresh dependency graph before any activity can start. */
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    /** Removes system permission dialogs without exercising camera, microphone, or phone hardware. */
    @get:Rule(order = 1)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.CAMERA
    )

    /** Observes Compose without automatically launching an unseeded activity. */
    @get:Rule(order = 2)
    val compose = createEmptyComposeRule()

    /** Resources owned exclusively by this test's Hilt component. */
    @Inject lateinit var environment: InstrumentedTestEnvironment

    /** Real repository used to seed endpoint and release-news state before launch. */
    @Inject lateinit var settings: SettingsRepository

    /** Real repository used to verify signup persistence and seed returning users. */
    @Inject lateinit var profile: ProfileRepository

    /** Real repository used to verify identity retention across activity launches. */
    @Inject lateinit var credentials: CredentialRepository

    private var activity: ActivityScenario<MainActivity>? = null
    private lateinit var screenshots: ReviewScreenshots

    /** Initializes isolated stores and the reserved endpoint before MainActivity is launched. */
    @Before
    fun setUp() {
        hilt.inject()
        runBlocking {
            withTimeout(10_000) {
                settings.setApiEndpoint(MockBackend.API_ENDPOINT)
            }
        }
    }

    /** Releases application work, transports, and disk stores after the activity has stopped. */
    @After
    fun tearDown() {
        runBlocking {
            withTimeout(10_000) {
                environment.close()
            }
        }
    }

    /** Signup submits a contacts-only form and retains the profile and identity after relaunch. */
    @Test
    fun signupPersistsAcrossActivityLaunches() {
        environment.backend.apply {
            expectIndex()
            expectRegistration()
            expectContact("Theo", "Test", "theo+android@example.invalid")
            expectIndex()
            expectIndex()
        }

        runScenario("signup") {
            waitForText("Angaben zu dir")
            Espresso.closeSoftKeyboard()
            checkpoint("01-signup")
            enterText("Vorname", "Theo")
            enterText("Nachname", "Test")
            enterText("Email", "theo+android@example.invalid")
            Espresso.closeSoftKeyboard()
            compose.onNodeWithText("Anmelden").performScrollTo().assertIsDisplayed()
            checkpoint("02-completed-form")
            compose.onNodeWithText("Anmelden").performClick()
            waitForText("Jetzt anrufen")
            checkpoint("03-home")

            runBlocking {
                withTimeout(10_000) {
                    assertEquals("Theo", profile.getFirstName())
                    assertEquals("Test", profile.getLastName())
                    assertEquals("theo+android@example.invalid", profile.getEmail())
                    assertEquals(MockBackend.USER_ID, credentials.getUserId())
                    assertEquals(newestNewsVersion, settings.getLastSeenNewsVersion())
                }
            }
            activity?.close()
            activity = null
            launchActivity()
            waitForText("Jetzt anrufen")
            compose.onNodeWithContentDescription("Menü").performClick()
            waitForText("Theo Test")
            compose.onNodeWithText(MockBackend.USER_ID).assertIsDisplayed()
            checkpoint("04-persisted-identity")
        }
    }

    /** The backend's schedule is displayed and continuation reaches the real home destination. */
    @Test
    fun closedServiceShowsScheduleAndAllowsContinuation() {
        seedReturningUser()
        environment.backend.expectIndex(open = false)

        runScenario("closed-service") {
            waitForText("Wir haben gerade geschlossen")
            compose.onNodeWithText(MockBackend.SCHEDULE).assertIsDisplayed()
            compose.onNodeWithText("Termin vereinbaren").assertIsDisplayed()
            checkpoint("01-closed")
            compose.onNodeWithText("Weiter").performScrollTo().performClick()
            waitForText("Jetzt anrufen")
            checkpoint("02-home")
        }
    }

    /** A failed index request presents the connection error and retry consumes a fresh response. */
    @Test
    fun backendFailureCanBeRetried() {
        seedReturningUser()
        environment.backend.expectIndex(status = HttpStatusCode.ServiceUnavailable)
        environment.backend.expectIndex()

        runScenario("connection-retry") {
            waitForText("Verbindung fehlgeschlagen")
            compose.onNodeWithText("Erneut versuchen").performScrollTo().assertIsDisplayed()
            checkpoint("01-error")
            compose.onNodeWithText("Erneut versuchen").performClick()
            waitForText("Jetzt anrufen")
            checkpoint("02-recovered")
        }
    }

    /** An incompatible API major version blocks signup and calling even for a new installation. */
    @Test
    fun mandatoryUpdateTakesPrecedenceOverSignup() {
        val nextMajor = BuildConfig.VERSION_NAME.substringBefore('.').toInt() + 1
        environment.backend.expectIndex(apiVersion = "$nextMajor.0.0")
        environment.backend.expectRegistration()

        runScenario("mandatory-update") {
            waitForText("Deine App benötigt ein Update")
            compose.onNodeWithText(
                "Bitte aktualisiere TOWER Assist über den Play Store, bevor du einen Anruf startest"
            ).assertIsDisplayed()
            compose.onNodeWithText("Anmelden").assertDoesNotExist()
            compose.onNodeWithText("Jetzt anrufen").assertDoesNotExist()
            compose.onNodeWithContentDescription("Menü").assertDoesNotExist()
            checkpoint("01-update-required")
        }
    }

    private fun seedReturningUser() = runBlocking {
        withTimeout(10_000) {
            profile.setFirstName("Theo")
            profile.setLastName("Test")
            profile.setEmail("theo+android@example.invalid")
            credentials.setUserId(MockBackend.USER_ID)
            settings.setLastSeenNewsVersion(newestNewsVersion)
        }
    }

    private fun enterText(label: String, value: String) {
        compose.onNode(hasText(label) and hasSetTextAction())
            .performScrollTo()
            .performTextInput(value)
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onNodeWithText(text).isDisplayed()
        }
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    private fun checkpoint(name: String) {
        compose.waitForIdle()
        screenshots.capture(name)
    }

    private fun launchActivity() {
        activity = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun runScenario(name: String, block: () -> Unit) {
        screenshots = ReviewScreenshots(name)
        try {
            launchActivity()
            block()
            environment.backend.assertComplete()
        } catch (failure: Throwable) {
            // Capture before closing the activity; a broken idle loop must not hide the failure.
            runCatching { screenshots.capture("failure") }.onFailure(failure::addSuppressed)
            runCatching { environment.backend.assertComplete() }.onFailure(failure::addSuppressed)
            throw failure
        } finally {
            activity?.close()
            activity = null
        }
    }
}
