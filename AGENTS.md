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

- `.github/workflows/ci.yml` calls the SHA-pinned
  `valomedia/github-workflows/.github/workflows/android-ci.yml` reusable workflow.
  It uses Temurin JDK 25,
  the `ubuntu-latest` runner's Android SDK,
  and the Gradle version pinned in `gradle/wrapper/gradle-wrapper.properties`.
  Build, lint, and unit tests run in parallel:

  ```shell
  ./gradlew assembleDebug --no-daemon
  ./gradlew lintDebug --no-daemon
  ./gradlew testDebugUnitTest --no-daemon
  ```

  The `unit-test-command` input also checks the XML reports for seven required Robolectric suites.
  Preserve this guard when changing the workflow.
  APK uploads are disabled.
  Instrumented tests run on an API 36 x86_64 emulator via `scripts/run-instrumented-tests.sh`.
  The `instrumented-test-review` artifact contains screenshots and Android test reports,
  including available failure screenshots.
  The shared workflow owns concurrency and cancels superseded runs on the same ref.

- Only `gradle/wrapper/gradle-wrapper.properties` is checked in.
  The wrapper jar and the `gradlew` scripts are ignored by git,
  so an opaque binary never enters the repository.
- If `./gradlew` is missing locally,
  bootstrap it with any locally installed Gradle:

  ```shell
  gradle :wrapper
  ```

  Then prefer `./gradlew` for follow-up commands.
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

## Testing notes

- `TowerAppInstrumentedTest` launches the real activity only after Hilt injection and store seeding.
  Keep the empty Compose rule and explicit `ActivityScenario` launch order.
  Test-only modules replace both Ktor clients, billing, preference stores, and application scope.
  Never leave the newsletter client live: signup sends contacts even without newsletter consent.
  Script all HTTP requests and assert the script is consumed.
  Keep calls, purchases, and external links outside these offline scenarios.
- `bash scripts/run-instrumented-tests.sh` runs connected tests and requires all review checkpoints.
  Add new checkpoint names to that script when extending the suite.
  See `README.md` for prerequisites, single-test execution, and screenshot locations.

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
- `android.util.Log` is not stubbed for plain unit tests
  (`unitTests.isReturnDefaultValues` is off),
  so any code path that logs needs a Robolectric test (`*RobolectricTest`),
  even when nothing else in it touches Android.
- `CallViewModel` cannot be built in a unit test,
  because it drags in Azure Communication Calling and location services.
  Logic that has to be tested lives in small injectable collaborators next to it
  (`TrialStarter` is one),
  and the `ViewModel` only forwards to them.
