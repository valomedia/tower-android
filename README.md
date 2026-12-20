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

Start one disposable Android emulator matching the app's target SDK (API 37).
The API 37 emulator image is published as `system-images;android-37.0;default;x86_64`;
SDK package names require the `.0` suffix even though `targetSdk` is `37`.
Run the same command used by CI:

```shell
bash .github/scripts/instrumented-tests.sh
```

The Android SDK's `adb` must be on `PATH`.
The script fixes portrait orientation, font scale and light mode on that emulator,
clears earlier screenshots, runs the tests and pulls the new PNGs.
It preserves test failures and also fails if any expected screenshot is missing or empty.
For tests without artifact collection, run `./gradlew :app:connectedDebugAndroidTest --no-daemon`.

The suite launches the real `MainActivity` with Hilt test bindings.
Ktor mock engines intercept both Tower and contacts/newsletter HTTP requests,
using production HTTP configuration, data sources and JSON deserialization.
Unexpected or missing requests fail the tests; nothing falls back to the live backend.
Each test has isolated on-disk preference stores and fake billing,
so neither existing user data nor Google Play is involved.
Camera, microphone and phone permissions are pre-granted.
Live calls, Azure Communication Services and purchase flows are outside this suite.

Scenarios cover fresh signup and persisted identity/profile navigation,
closed-service opening hours and continuation,
HTTP failure and retry, and the mandatory-update gate.
Assertions verify behavior and HTTP exchanges before capturing eight named PNGs,
following the activity/screenshot approach in `valomedia/Jetnews`.
Screenshots are for human review, not automated pixel comparisons.

In GitHub Actions, download the **tower-instrumented-tests** artifact from the CI run.
Review the PNGs for clipped text, layout problems and incorrect screen content;
the artifact also includes connected-test HTML reports and raw results.
Locally, screenshots are in `build/instrumented-test-screenshots/`
and the report is in `app/build/reports/androidTests/connected/`.
Available screenshots and reports are retained even when a test fails;
a failure before capture can leave only partial output.
