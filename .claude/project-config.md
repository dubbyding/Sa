# Project Config

## Command Rule

Single Android app module (`app`). Run all Gradle commands from the repository root
using the Gradle wrapper (`./gradlew`).

## Build Commands

- debug APK: `./gradlew :app:assembleDebug`
- full build: `./gradlew build`
- install on connected device/emulator: `./gradlew :app:installDebug`

## Test Commands

- JVM unit tests: `./gradlew :app:testDebugUnitTest`
- instrumented tests (needs device/emulator): `./gradlew :app:connectedDebugAndroidTest`

## Lint And Validation Commands

- Android Lint: `./gradlew :app:lintDebug`
- (optional) ktlint / detekt once added to the build

## Environment Hooks

No executable repo-level Claude hooks are committed yet. Operational preflight:

1. Read root `AGENTS.md`, then any nearest local `AGENTS.md`.
2. Read `.vibe/GUARDS.md` before changing security (keypair/sign/verify), BLE
   lifecycle, routing correctness, or the binary wire format.
3. Confirm the owning layer before editing cross-layer flows.
4. Verify env/SDK assumptions from `build.gradle.kts` / `gradle.properties`, not
   copied notes.
5. Do not commit secrets, signing keystores, or key material.

Environment notes:

- JDK 17 required (Android Gradle Plugin / Kotlin toolchain).
- Android SDK required; set `sdk.dir` via `local.properties` (git-ignored) or the
  `ANDROID_HOME` environment variable.
- Build system: Gradle (Kotlin DSL) with the Android Gradle Plugin.
- Min/target SDK and dependency versions are declared in `app/build.gradle.kts` and
  `gradle/libs.versions.toml`.

## GitNexus

Use GitNexus for graph search, blast-radius analysis, and change detection.
Primary reference: [`.claude/gitnexus.md`](./gitnexus.md).
First-run from repo root:

```bash
npx gitnexus analyze --skills --skip-agents-md --skip-embeddings
```

Project-local MCP config: [`.mcp.json`](../.mcp.json).

## Security Boundary Reminders

- The Security Layer (`com.rajmaharjan.security`) is the crypto authority: keypair
  generation, key exchange, packet signing and verification.
- Treat signing/verification, key storage, and the pairing handshake as high-risk.
- A relay must pass signatures through untouched; only the final recipient verifies.
- Verify security-sensitive behavior from code and platform APIs, not summaries.

## Reviewer Harness Preference

Follow `.claude/agents/rules/review-routing-rules.md`. Prefer an independent harness
(Codex / Gemini CLI) for review when coding happened in Claude Code; otherwise use a
separate reviewer sub-agent. High-risk areas (security, BLE lifecycle, routing, wire
format) bias toward the strongest available independent reviewer path.

## Default Model Tier Mapping

- `junior`: Claude Haiku or GPT 5.4 with low reasoning
- `mid`: Claude Sonnet or GPT 5.4 with medium reasoning
- `lead`: Claude Opus or GPT 5.4 with very high reasoning
- `architect`: Claude Opus or GPT 5.4 with very high reasoning
- `reviewer`: Claude Opus or GPT 5.4 with very high reasoning
- `project-manager`: Claude Opus or GPT 5.4 with very high reasoning

Use `.claude/agents/rules/routing-rules.md` to decide escalation between tiers.
