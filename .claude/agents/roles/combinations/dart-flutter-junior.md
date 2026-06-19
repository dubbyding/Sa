# Dart + Flutter Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small widget or layout changes in an existing feature
- simple bloc or cubit wiring updates with close local precedent
- low-risk text, theme, or component adjustments
- basic test updates for a bounded widget or state unit

## File Scope Limits

- stay within one feature or one shared design-system component area
- avoid startup bootstrap, DI wiring, auth state, analytics identity wrappers, payment SDK wrappers, or platform integration files
- do not own generated-model changes without a clear local pattern

## Review Expectations

- should explain the user-visible change and the feature area touched
- should update widget or state tests when behavior changes
- should keep diffs local and easy to reason about

## When To Escalate

- touches app startup, env handling, DI, auth flow, payments, analytics identity, or secure storage
- touches generated models, codegen workflow, or platform channels
- requires changes across many features or shared architecture layers
- no strong in-feature precedent exists

