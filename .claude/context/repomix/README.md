# Repomix Artifacts

Generated discovery artifacts for the Sā repository. None are committed yet — this is
the initial scaffold.

## Scan Strategy

Single Android app module, so a focused pack is enough:

- `app-index.md`
  - structural scan of the `app` module
  - generate with `--compress` so output emphasizes structure, code, and config

## Directories To Scan

- `app/src/main/java/com/rajmaharjan/` — application code, by layer
- `app/src/main/res/` — resources
- build files: `app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts`,
  `gradle/libs.versions.toml`

## Generate

```bash
npx repomix --compress --output .claude/context/repomix/app-index.md app
```

Regenerate after structural changes (new layers, new packages, dependency changes).
Repomix packs feed the human-readable context docs; GitNexus provides graph search /
impact / change detection.
