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

/**
 * Owns one test's HTTP transports, application work, and real disk-backed preference stores.
 * Stores survive activity relaunches but never share files with another test or the installed app.
 * Close the activity before calling [close] so its collectors have already stopped.
 */
@Singleton
class InstrumentedTestEnvironment @Inject constructor(@ApplicationContext context: Context) {
    private val directory = File(context.cacheDir, "instrumented-stores/${UUID.randomUUID()}")
    private val applicationJob = SupervisorJob()
    private val storesJob = SupervisorJob()
    private val storesScope = CoroutineScope(Dispatchers.IO + storesJob)

    /** The only HTTP transports available to the application under test. */
    val backend = MockBackend()

    /** Main-thread application work, explicitly cancelled during teardown. */
    val appScope = CoroutineScope(Dispatchers.Main + applicationJob)

    /** Initially empty settings, including release-news and trial state. */
    val settings = store("settings")

    /** Initially empty backend credentials. */
    val credentials = store("credentials")

    /** Initially empty signup information. */
    val profile = store("profile")

    /** Stops asynchronous work before closing transports and deleting isolated store files. */
    suspend fun close() {
        applicationJob.cancelAndJoin()
        try {
            backend.close()
        } finally {
            storesJob.cancelAndJoin()
            check(directory.deleteRecursively()) { "Could not remove test stores at $directory" }
        }
    }

    private fun store(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = storesScope) {
            File(directory, "$name.preferences_pb")
        }
}

/** Keeps production data sources and repositories while replacing their external dependencies. */
@Module
@TestInstallIn(
    components = [SingletonComponent::class],
    replaces = [
        HttpClientModule::class,
        PreferencesDataStoreModule::class,
        CoroutineScopeModule::class,
        BillingDataSourceModule::class
    ]
)
object InstrumentedTestModule {
    /** Provides the strict Tower HTTP transport. */
    @Provides
    @TowerHttpClient
    fun towerClient(environment: InstrumentedTestEnvironment): HttpClient = environment.backend.towerClient

    /** Intercepts all newsletter and contact submissions. */
    @Provides
    @NewsletterHttpClient
    fun newsletterClient(environment: InstrumentedTestEnvironment): HttpClient = environment.backend.newsletterClient

    /** Provides the test's real settings store. */
    @Provides
    @SettingsDataStore
    fun settings(environment: InstrumentedTestEnvironment): DataStore<Preferences> = environment.settings

    /** Provides the test's real credential store. */
    @Provides
    @CredentialsDataStore
    fun credentials(environment: InstrumentedTestEnvironment): DataStore<Preferences> = environment.credentials

    /** Provides the test's real profile store. */
    @Provides
    @ProfileDataStore
    fun profile(environment: InstrumentedTestEnvironment): DataStore<Preferences> = environment.profile

    /** Provides application-lifetime work with test-owned cancellation. */
    @Provides
    @AppScope
    fun appScope(environment: InstrumentedTestEnvironment): CoroutineScope = environment.appScope

    /** Prevents the foreground subscription refresh from contacting Google Play. */
    @Provides
    @Singleton
    fun billing(): BillingDataSource = DummyBillingDataSource()
}
