# AGENTS.md – Tower Android

## Commands

* `gradle :wrapper` - install gradle wrapper.
* `./gradlew lintDebug --no-daemon` - run lint.

## Testing

* `./gradlew :app:testDebugUnitTest --no-daemon` - run normal test suite.

## Architecture

* `app/src/` - implementation and tests.
* `gradle/` - dependency configuration.
* `app/src/main/java/media/valo/tower_android/ui/TowerApp.kt` - app scaffold and compose navigation graph.
