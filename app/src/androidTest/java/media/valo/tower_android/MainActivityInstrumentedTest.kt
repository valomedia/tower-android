/*
 * Copyright (c) 2026 valo.media GmbH
 * All rights reserved.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package media.valo.tower_android

import android.Manifest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.ktor.http.HttpStatusCode
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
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

/** Exercise real activity startup and navigation against strict, offline HTTP fixtures. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class MainActivityInstrumentedTest {
    /** Create a fresh Hilt component before preparing any application state. */
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    /** Attach Compose assertions without launching an activity before fixtures are ready. */
    @OptIn(ExperimentalTestApi::class)
    @get:Rule(order = 1)
    // Queue IO resumptions for the Compose clock to drain on the UI thread.
    // The default unconfined dispatcher can resume navigation on a DataStore worker.
    val compose = createEmptyComposeRule(effectContext = StandardTestDispatcher())

    /** Keep runtime permission dialogs out of app navigation and review screenshots. */
    @get:Rule(order = 2)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.READ_PHONE_STATE
    )

    /** Test-owned HTTP clients, persistence files and application coroutine scope. */
    @Inject lateinit var environment: InstrumentedTestEnvironment
    /** Real settings repository used to seed startup gates before launch. */
    @Inject lateinit var settings: SettingsRepository
    /** Real credential repository used for persisted registration assertions. */
    @Inject lateinit var credentials: CredentialRepository
    /** Real profile repository used for signup persistence assertions. */
    @Inject lateinit var profile: ProfileRepository

    private var scenario: ActivityScenario<MainActivity>? = null

    /** Seed isolated settings before the activity can start any HTTP or billing work. */
    @Before
    fun prepare() {
        hilt.inject()
        runBlocking {
            settings.setApiEndpoint(MockBackend.ENDPOINT)
            settings.setLastSeenNewsVersion(newestNewsVersion)
        }
    }

    /** Close the activity and owned resources, checking even swallowed HTTP failures. */
    @After
    fun cleanUp() {
        if (!::environment.isInitialized) return
        try {
            scenario?.close()
            environment.backend.assertComplete()
        } finally {
            runBlocking { environment.close() }
        }
    }

    /** Register once, submit synthetic contact data and retain the profile across activity launches. */
    @Test
    fun freshSignupPersistsIdentityAndProfile() {
        environment.backend.enqueueIndex()
        environment.backend.enqueueRegistration()
        environment.backend.enqueueContactSignup()
        environment.backend.enqueueIndex()
        launch()
        awaitText("Angaben zu dir")
        enter("Vorname", "Theo")
        enter("Nachname", "Test")
        enter("Email", "theo@example.invalid")
        closeSoftKeyboard()
        compose.onNodeWithText("Anmelden").performScrollTo().assertIsDisplayed()
        compose.saveScreenshot("signup-completed-form")
        compose.onNodeWithText("Anmelden").performClick()
        awaitText("Jetzt anrufen")
        compose.saveScreenshot("signup-home")
        runBlocking {
            assertEquals(MockBackend.USER_ID, credentials.getUserId())
            assertEquals("Theo", profile.getFirstName())
            assertEquals("Test", profile.getLastName())
            assertEquals("theo@example.invalid", profile.getEmail())
        }
        environment.backend.assertComplete()

        // Relaunch with the same files: no new registration or signup is allowed.
        scenario?.close()
        environment.backend.enqueueIndex()
        launch()
        awaitText("Jetzt anrufen")
        compose.onNodeWithContentDescription("Menü").performClick()
        awaitText("Theo Test")
        compose.onNodeWithText(MockBackend.USER_ID).assertIsDisplayed()
        compose.onNodeWithText("Benutzerprofil").assertIsDisplayed()
        compose.onNodeWithText("Abo").assertIsDisplayed()
        compose.saveScreenshot("signup-persisted-navigation")
    }

    /** Display backend-provided opening hours and allow explicit continuation to home. */
    @Test
    fun closedServiceShowsScheduleAndContinue() {
        seedReturningUser()
        environment.backend.enqueueIndex(serviceStatus = "closed")
        launch()
        awaitText("Wir haben gerade geschlossen")
        compose.onNodeWithText(MockBackend.SCHEDULE).assertIsDisplayed()
        compose.onNodeWithText("Termin vereinbaren").assertIsDisplayed()
        compose.saveScreenshot("service-closed")
        compose.onNodeWithText("Weiter").performClick()
        awaitText("Jetzt anrufen")
        compose.saveScreenshot("service-closed-continued")
    }

    /** Surface a real HTTP 503 and recover through the visible retry action. */
    @Test
    fun backendFailureCanBeRetried() {
        seedReturningUser()
        environment.backend.enqueueIndex(status = HttpStatusCode.ServiceUnavailable)
        environment.backend.enqueueIndex()
        launch()
        awaitText("Verbindung fehlgeschlagen")
        compose.saveScreenshot("connection-error")
        compose.onNodeWithText("Erneut versuchen").performClick()
        awaitText("Jetzt anrufen")
        compose.onNodeWithText("Verbindung fehlgeschlagen").assertDoesNotExist()
        compose.saveScreenshot("connection-recovered")
    }

    /** Prefer the mandatory update gate over signup and closed-service navigation. */
    @Test
    fun incompatibleBackendRequiresUpdate() {
        runBlocking { credentials.setUserId(MockBackend.USER_ID) }
        val nextMajor = BuildConfig.VERSION_NAME.substringBefore('.').toInt() + 1
        environment.backend.enqueueIndex(serviceStatus = "closed", apiVersion = "$nextMajor.0.0")
        launch()
        awaitText("Deine App benötigt ein Update")
        compose.onNodeWithText("Angaben zu dir").assertDoesNotExist()
        compose.onNodeWithText("Wir haben gerade geschlossen").assertDoesNotExist()
        compose.onNodeWithText("Jetzt anrufen").assertDoesNotExist()
        compose.onNodeWithContentDescription("Menü").assertDoesNotExist()
        compose.saveScreenshot("mandatory-update")
    }

    private fun seedReturningUser() = runBlocking {
        credentials.setUserId(MockBackend.USER_ID)
        profile.setFirstName("Theo")
        profile.setLastName("Test")
        profile.setEmail("theo@example.invalid")
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun enter(label: String, value: String) {
        compose.onNode(hasText(label) and hasSetTextAction())
            .performScrollTo().performTextInput(value)
    }

    private fun awaitText(text: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text).assertIsDisplayed()
    }
}
