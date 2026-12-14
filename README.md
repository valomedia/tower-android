# Tower Android

Android app for TOWER.

## Build instructions

First, install `gradlew` by running:

```shell
gradle :wrapper
```

With `gradlew` installed, you can build the project by running:

```shell
gradlew build
```

You can run Android lint locally with:

```shell
./gradlew lintDebug --no-daemon
```

The gradle version is pinned in `gradle/wrapper/gradle-wrapper.properties`, which is the only
wrapper file checked into the repository. The wrapper jar and the `gradlew` scripts are generated
locally and stay untracked, so change the gradle version by editing `distributionUrl` in that file.
Renovate proposes gradle updates the same way.

Gradle 9.5.x is the highest version the current build can use: the Android Gradle Plugin 8.x binds
to a gradle internal API that gradle removed in 9.6.0, and 8.13.2 is the last 8.x release, so
moving past gradle 9.5.x means migrating to the Android Gradle Plugin 9.

The gradle wrapper and the gradle version it uses will automatically be updated to the correct
version during each build, if outdated. However, if the version of gradle used during the last build
is too old to start the current build (for example because you haven't built the project for a
while), you might get an error about your gradle version being too old. In this case, just re-run
the first command to get the correct version.

## Instrumented tests and review screenshots

The suite in `app/src/androidTest` launches the real `MainActivity` on an emulator.
It covers signup and identity persistence across activity launches,
closed-service opening hours and continuation,
HTTP failure and retry,
and the mandatory-update gate.
Each scenario checks UI behavior and the exact sequence of backend requests.

### Run locally

Use JDK 25, Android SDK platform 37, and a running API 33+ emulator.
CI uses API 36 with x86_64.
No backend process, credentials, Google Play account, or physical device is required.
Generate the wrapper with `gradle :wrapper` if `./gradlew` is missing.

```shell
# Compile both APKs without starting an emulator.
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon

# With one emulator connected, run all scenarios and require the nine review PNGs.
bash scripts/run-instrumented-tests.sh
```

For comparable screenshots, use a portrait emulator with the default font scale
and light mode, as CI does.
Tests grant the home screen's camera, microphone, and phone-state permissions
without accessing those devices.
They do not start calls, make purchases, open booking links, or launch the Play Store.

### Review results

Download the **instrumented-test-review** artifact from the CI run.
The shared workflow uploads available screenshots and reports even after test failure.
Locally, Gradle writes:

- PNGs: `app/build/outputs/connected_android_test_additional_output/`,
  under device-specific directories containing `screenshots/<scenario>/`.
- HTML reports: `app/build/reports/androidTests/connected/`.
- Test results: `app/build/outputs/androidTest-results/connected/`.

Review the numbered checkpoints for layout, clipping, readability, and navigation state.
These are human-review images, not pixel-based golden tests.
An assertion failure also attempts a `failure.png` capture before the activity closes.
The run script removes old host screenshots and fails if any required checkpoint is missing.

For a single test during development, run Gradle directly:

```shell
./gradlew :app:connectedDebugAndroidTest --no-daemon \
  -Pandroid.testInstrumentationRunnerArguments.class=media.valo.tower_android.TowerAppInstrumentedTest#backendFailureCanBeRetried
```

When running directly from Android Studio without Gradle's `additionalTestOutputDir`,
PNGs fall back to the app's external files directory.
Export them with:

```shell
mkdir -p app/build
adb pull /sdcard/Android/data/media.valo.tower_android/files/review-output app/build/review-output
```

### Isolation and extending the suite

`InstrumentedTestRunner` uses Hilt's test application.
`InstrumentedTestModule` replaces both HTTP clients with strict Ktor `MockEngine` transports,
uses an offline billing source,
and provides fresh disk-backed DataStores and a cancellable application scope for each test.
Production repositories, HTTP data sources, serializers, ViewModels, and navigation remain in use.
The tests exercise the HTTP contract, not OkHttp sockets, TLS, or the production client providers.
All replacements live in `androidTest`; the production app has no test-mode switch.

Script responses before launching the activity,
wait for observable UI states rather than sleeps,
and assert the request script is fully consumed.
The newsletter client must remain mocked:
signup sends a contacts-only request even when newsletter consent is unchecked.
Use only synthetic profile data.
Add new checkpoint paths to `scripts/run-instrumented-tests.sh` when extending the suite.
