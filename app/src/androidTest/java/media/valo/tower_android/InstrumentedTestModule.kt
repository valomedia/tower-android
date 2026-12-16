/*
 * Copyright (c) 2026 valo.media GmbH
 * All rights reserved.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package media.valo.tower_android

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import io.ktor.client.HttpClient
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import media.valo.tower_android.data.remote.billing.BillingDataSource
import media.valo.tower_android.data.remote.billing.BillingDataSourceModule
import media.valo.tower_android.data.remote.billing.DummyBillingDataSource
import media.valo.tower_android.utils.AppScope
import media.valo.tower_android.utils.CoroutineScopeModule
import media.valo.tower_android.utils.CredentialsDataStore
import media.valo.tower_android.utils.HttpClientModule
import media.valo.tower_android.utils.NewsletterHttpClient
import media.valo.tower_android.utils.PreferencesDataStoreModule
import media.valo.tower_android.utils.ProfileDataStore
import media.valo.tower_android.utils.SettingsDataStore
import media.valo.tower_android.utils.TowerHttpClient
import media.valo.tower_android.utils.configureNewsletterHttpClient
import media.valo.tower_android.utils.configureTowerHttpClient

/** Own all resources that must be isolated and shut down after each instrumented test. */
@Singleton
class InstrumentedTestEnvironment @Inject constructor(@ApplicationContext context: Context) {
    private val directory = File(context.cacheDir, "instrumented-tests/${UUID.randomUUID()}")
    private val storageJob = SupervisorJob()
    private val storageScope = CoroutineScope(Dispatchers.IO + storageJob)
    private val appJob = SupervisorJob()

    /** Production-style main-thread app scope, cancelled during test teardown. */
    val appScope = CoroutineScope(Dispatchers.Main + appJob)
    /** Strict HTTP script shared by Tower and contacts/newsletter clients. */
    val backend = MockBackend()
    private val towerEngine = backend.engine()
    private val newsletterEngine = backend.engine()
    /** Real Ktor response validation and deserialization over an offline transport. */
    val towerClient = HttpClient(towerEngine) { configureTowerHttpClient() }
    /** Offline newsletter transport using the production client configuration. */
    val newsletterClient = HttpClient(newsletterEngine) { configureNewsletterHttpClient() }
    /** Isolated on-disk settings store; the real data source remains in use. */
    val settings = dataStore("settings")
    /** Isolated on-disk identity store. */
    val credentials = dataStore("credentials")
    /** Isolated on-disk profile store. */
    val profile = dataStore("profile")

    private fun dataStore(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = storageScope) {
            File(directory, "$name.preferences_pb")
        }

    /** Stop writers and background work before removing this test's files. */
    suspend fun close() {
        appJob.cancelAndJoin()
        towerClient.close()
        newsletterClient.close()
        towerEngine.close()
        newsletterEngine.close()
        storageJob.cancelAndJoin()
        check(directory.deleteRecursively()) { "Could not delete test stores: $directory" }
    }
}

/** Replace external services and storage locations, not repositories or application screens. */
@Module
@TestInstallIn(
    components = [SingletonComponent::class],
    replaces = [
        HttpClientModule::class,
        PreferencesDataStoreModule::class,
        BillingDataSourceModule::class,
        CoroutineScopeModule::class
    ]
)
object InstrumentedTestModule {
    /** Supply the scriptable Tower transport. */
    @Provides
    @TowerHttpClient
    fun towerClient(environment: InstrumentedTestEnvironment): HttpClient = environment.towerClient

    /** Intercept contacts and newsletter submissions as well as Tower traffic. */
    @Provides
    @NewsletterHttpClient
    fun newsletterClient(environment: InstrumentedTestEnvironment): HttpClient = environment.newsletterClient

    /** Keep application coroutines within this test's lifetime. */
    @Provides
    @AppScope
    fun appScope(environment: InstrumentedTestEnvironment): CoroutineScope = environment.appScope

    /** Retain real settings persistence in a test-specific file. */
    @Provides
    @SettingsDataStore
    fun settings(environment: InstrumentedTestEnvironment): DataStore<Preferences> = environment.settings

    /** Retain real credential persistence in a test-specific file. */
    @Provides
    @CredentialsDataStore
    fun credentials(environment: InstrumentedTestEnvironment): DataStore<Preferences> = environment.credentials

    /** Retain real profile persistence in a test-specific file. */
    @Provides
    @ProfileDataStore
    fun profile(environment: InstrumentedTestEnvironment): DataStore<Preferences> = environment.profile

    /** Prevent foreground purchase refresh from connecting to Google Play. */
    @Provides
    @Singleton
    fun billing(): BillingDataSource = DummyBillingDataSource()
}
