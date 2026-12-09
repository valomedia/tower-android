# AGENTS.md – Tower Android

## Scope

These instructions apply to the whole repository.

## Project shape

- This is a single-module Android app.
  The only Gradle module is `:app`.
- Application code lives under `app/src/main/java/media/valo/tower_android`.
  Keep the existing package name with the underscore.
- `MainActivity.kt` and `TowerAndroidApplication.kt` are the Android entry points.
  `ui/TowerApp.kt` wires the Compose navigation graph.
- UI code uses Jetpack Compose,
  Navigation Compose,
  and Material 3.
  Screens live under `ui/routes/<route>`,
  shared UI elements live under `ui/elements`,
  and theme files live under `ui/theme`.
- Data access is split between `data/local` and `data/remote`.
  Repositories wrap data sources,
  and Hilt modules bind concrete implementations.
- Local persistence uses AndroidX DataStore.
  Remote API access uses Ktor clients.
  Calling and video features use Azure Communication Calling and Android camera APIs.
- Unit tests live under `app/src/test`.
  Instrumented Android tests live under `app/src/androidTest`.

## Build and verification

- CI uses JDK 17,
  the Android SDK,
  the Gradle version pinned in `gradle/wrapper/gradle-wrapper.properties`,
  and runs:

  ```shell
  ./gradlew testDebugUnitTest --no-daemon
  ```

- Only `gradle/wrapper/gradle-wrapper.properties` is checked in.
  The wrapper jar and the `gradlew` scripts are ignored by git,
  so an opaque binary never enters the repository.
- If `./gradlew` is missing locally,
  bootstrap it with any locally installed Gradle:

  ```shell
  gradle :wrapper
  ```

  Then prefer `./gradlew` for follow-up commands.
  If the bootstrapping Gradle is too old to read `build.gradle.kts`,
  restore the checked-in `distributionUrl` before invoking `./gradlew`;
  otherwise bootstrapping silently replaces the pinned version with the old Gradle.
  Keep the task name qualified.
  `gradle.properties` enables configure-on-demand,
  so a bare `gradle wrapper` makes Gradle configure every project while searching for a matching
  task,
  which applies the Android Gradle Plugin and ties the bootstrapping Gradle to AGP's supported
  range.
- Useful verification commands are:

  ```shell
  ./gradlew testDebugUnitTest --no-daemon
  ./gradlew lintDebug --no-daemon
  ./gradlew build --no-daemon
  ```

## Kotlin and Compose conventions

- The project uses official Kotlin code style.
  Keep four-space indentation and follow the formatting already present in nearby files.
- Preserve the repository's file headers in Kotlin,
  Gradle,
  XML,
  and properties files.
  Add a matching header for new source/config files when it fits the surrounding pattern.
- Use `@Serializable` route objects for Navigation Compose destinations,
  matching the existing route files.
- Compose screens should expose preview functions when practical.
  Existing previews use dummy data sources and `AppBarPreview` helpers.
- Keep UI text consistent with the app's current German user-facing copy.
- Prefer small route-specific `ViewModel` classes in the same route package.
  Inject dependencies with Hilt instead of constructing production data sources in UI code.

## Dependency injection and generated code

- Hilt is configured through the Android Gradle plugin and KSP.
  Add or update `@Module`,
  `@InstallIn`,
  `@Provides`,
  and qualifier annotations in source files;
  never hand-edit generated Hilt or KSP output.
- Build output,
  generated sources,
  Gradle caches,
  local SDK paths,
  Android Studio settings,
  and release artifacts are ignored.
  Do not commit files from `.gradle/`,
  `build/`,
  `app/build/`,
  `local.properties`,
  `.idea/`,
  or `app/release/`.

## Subscription behavior

- Billing and trials are informational for calling.
  Never gate or end calls based on trial expiry,
  subscription ownership,
  billing availability,
  or advertised minute allowances.
  The expiry reminder is dismissible and remembers acknowledgement.
- Trial eligibility migration and first-call recording are atomic DataStore operations.
  Preserve recorded timestamps;
  untracked upgrades are expired,
  not eligible for a restarted trial.
- The billing data source is a singleton.
  Purchase callbacks outlive pricing navigation;
  a successful checkout launch is not a completed purchase.
  Existing, suspended, or pending subscriptions prevent a second purchase.
  Inventory queries must include suspended subscriptions;
  Play omits them by default even though they can resume charging.
  Show suspended ownership separately from active tiers.
  In-app tier replacement is not implemented;
  direct existing subscribers to Google Play management instead.
- Pricing observes purchase and restoration errors through `BillingState.error`.
  Do not copy them into UI-local errors that outlive repository recovery.
- Confirmed callbacks enqueue acknowledgement independently of inventory refresh.
  WorkManager owns acknowledgement attempts and durable exponential retries;
  keep its Hilt worker factory and lazy scheduler initialization intact.
  Work names must hash purchase tokens, never expose them.
- Play purchase callbacks expose no checkout ID;
  broadcasts can reach a replacement client late.
  Callbacks update ownership globally but must never release a checkout reservation.
  Release every handed-off reservation only after its own checkout UI finishes
  and an inventory query started afterward succeeds.
  Nonempty inventory does not prove that the current checkout UI has finished.
  `CheckoutReturnObserver` relies on Billing's `ProxyBillingActivity` finishing lifecycle;
  verify that boundary when upgrading Billing, rather than using a checkout timeout.

## Testing notes

- Unit tests use JUnit 4.
  Follow the existing backtick test-name style for behavior descriptions.
- Prefer fake or dummy data sources for tests and previews.
  Do not make tests depend on live backend services,
  camera hardware,
  location services,
  or Azure Communication Calling unless the test is explicitly instrumented for that dependency.
- Google Play Billing cannot be reached from tests.
  `ProductDetails` can only be built from the Play Store's JSON through a package-private
  constructor,
  so the test factory for it lives under `app/src/test/java/com/android/billingclient/api`.
  Tests that map billing types need Robolectric,
  because the library uses `org.json` and `TextUtils`.
  Use `PlayBillingAdapter` fakes for purchase lifecycle tests,
  and keep purchase tokens out of diagnostics.
- Inject `FakeTrialClock` into `SettingsRepository` for trial tests.
  Advance it explicitly rather than waiting on wall time;
  fixed historic timestamps are otherwise correctly treated as expired.
- `android.util.Log` is not stubbed for plain unit tests
  (`unitTests.isReturnDefaultValues` is off),
  so any code path that logs needs a Robolectric test (`*RobolectricTest`),
  even when nothing else in it touches Android.
- `CallViewModel` cannot be built in a unit test,
  because it drags in Azure Communication Calling and location services.
  Logic that has to be tested lives in small injectable collaborators next to it
  (`TrialStarter` is one),
  and the `ViewModel` only forwards to them.
