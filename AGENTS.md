# AGENTS.md – Tower Android

## Commands

* `gradle :wrapper` - install gradle wrapper.
* `./gradlew lintDebug --no-daemon` - run lint.

## Testing

* `./gradlew :app:testDebugUnitTest --no-daemon` - run normal test suite.

## Localization

* Keep app-owned text in `app/src/main/res/values/strings.xml` (English fallback)
  and `app/src/main/res/values-de/strings.xml` (German).
  Android selects the device or system per-app language;
  `res/xml/locales_config.xml` declares English and German support.
* Resolve strings in Compose with `stringResource` and `pluralStringResource`.
  Models, ViewModels, and billing errors use `utils/UiText.kt`
  so retained messages resolve in the language used when displayed.
* Translate all historical release notes,
  preserving their HTML and links.
  Do not translate server-provided opening hours or store-provided subscription descriptions.
* Localization coverage and English/German/fallback rendering tests are part of the normal test suite.
  Pin locale qualifiers in UI tests that assert literal text;
  method-level Robolectric qualifiers replace class-level qualifiers.

## Architecture

* `app/src/` - implementation and tests.
* `gradle/` - dependency configuration.
* `app/src/main/java/media/valo/tower_android/ui/TowerApp.kt` - app scaffold and compose navigation graph.
