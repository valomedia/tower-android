# AGENTS.md – Tower Android

## Commands

* `gradle :wrapper` - install gradle wrapper.
* `./gradlew lintDebug --no-daemon` - run lint.

## Testing

* `./gradlew :app:testDebugUnitTest --no-daemon` - run normal test suite.
* `./gradlew :app:assembleDebugAndroidTest --no-daemon` - compile instrumented tests without a device.
* `bash .github/scripts/instrumented-tests.sh` - run instrumented tests on one booted disposable emulator
  and collect review screenshots; requires `adb` on `PATH`.
  See README for artifacts and coverage.
* Instrumented tests keep real activity, HTTP data sources and preference repositories.
  Seed the strict HTTP script and isolated stores before launching the activity;
  never replace mock transports with live services.

## Architecture

* `app/src/` - implementation and tests.
* `gradle/` - dependency configuration.
* `app/src/main/java/media/valo/tower_android/ui/TowerApp.kt` - app scaffold and compose navigation graph.
