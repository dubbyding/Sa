# Kotlin Standard

Conventions for Kotlin in this Android app. Defers to the official Kotlin coding
conventions (`kotlin.code.style=official`, set in `gradle.properties`).

## Style

- 4-space indentation; no tabs. One top-level declaration per file is preferred for
  public types.
- Package names are lowercase, no underscores, under `com.rajmaharjan.*`.
- Class names `PascalCase`; functions/properties `camelCase`; constants
  `UPPER_SNAKE_CASE` (`const val` / top-level `val`).
- Prefer expression bodies for one-liners; trailing commas allowed.

## Language Use

- Prefer `val` over `var`; immutability by default.
- Use null-safety deliberately — avoid `!!`; prefer `?.`, `?:`, and smart casts.
- Use data classes for value/wire models; sealed classes/interfaces for closed
  hierarchies (e.g. message types, connection state).
- Prefer `when` exhaustiveness over `if/else` chains for sealed types.
- Use extension functions to keep call sites readable, not to hide complexity.

## Concurrency

- Use coroutines and `Flow` for async work (BLE callbacks, audio streams).
- Do not block GATT/binder callback threads; hand off to a dispatcher.
- Scope coroutines to a lifecycle (`viewModelScope`, `lifecycleScope`) — never leak
  `GlobalScope`.

## Errors & Resources

- Model recoverable failures as return types (`Result`, sealed results), not control
  flow via exceptions where a value fits.
- Close BLE/audio resources deterministically (`use {}` / explicit lifecycle teardown).

## Testing

- JUnit4 for JVM unit tests under `app/src/test/`.
- Keep layer logic testable off-device; isolate Android framework types behind
  interfaces.

> No separate Kotlin framework standard is needed; Android-specific guidance lives in
> [`../frameworks/android.md`](../frameworks/android.md).
