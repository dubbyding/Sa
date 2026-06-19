# Dart

Status: company-customizable standard

Used in:

- `mobile-app`
- `mobile-app/packages/design_system`

This standard is for the Flutter mobile and web app code in this repo. It follows the current structure of entrypoint flavors, DI via `get_it`, generated models, shared design-system code, and bloc or cubit driven state.

## Naming Conventions

- File names should remain snake_case.
- Class, enum, extension, and typedef names should use PascalCase.
- Variables, parameters, and methods should use lowerCamelCase.
- Widget class names should describe UI purpose, not just appearance. Prefer `HomeQuickActionsWidget` over `BlueCard`.
- Cubit, bloc, state, and event names should follow the existing family naming so related files are easy to trace.
- Generated files must keep their generated suffix patterns such as `.g.dart` and `.freezed.dart`.
- Flavor entrypoints should keep the established `main_<env>.dart` naming scheme.

## Structure Preferences

- Keep feature-first structure where possible:
  - feature views and widgets
  - feature state management
  - feature models
  - shared utilities only when reuse is proven
- Shared UI primitives belong in the design system or established shared component areas, not copied into each feature.
- App bootstrap code should remain in the existing startup and environment layers rather than spreading initialization across random widgets.
- Platform-specific integrations such as Firebase, Smartlook, CleverTap, PostHog, Plaid, and local auth should stay behind utility or manager classes.
- Business logic should not live inside large widget build methods. Move it into cubits, blocs, services, or helpers with clear ownership.
- Generated API or serialization code should remain derived from source models, not hand-edited.

## Error Handling Rules

- Failures from network, analytics, auth, and device integrations should be classified before they reach UI state.
- Catch exceptions at integration boundaries and convert them into domain or presentation-friendly outcomes.
- Global error capture is appropriate for crash reporting, but local flows still need explicit recovery behavior.
- Do not swallow errors in startup, payment, auth, or secure-storage flows.
- UI error states should be intentional and testable rather than hidden behind fallback null checks.
- If a vendor SDK failure is non-critical, record it and continue in a degraded mode instead of letting initialization partially succeed with unknown state.

## Logging Rules

- Use the project’s established logging and analytics utilities instead of scattered `print` statements in production code.
- Logs should help trace environment bootstrap, auth state, network failures, and feature gating without exposing secrets.
- Do not log OTPs, tokens, biometric material, secure-storage contents, or raw KYC payloads.
- Debug logging is acceptable around initialization and feature flags in dev-oriented paths, but it should not flood release logs.
- When vendor SDK setup fails, log both the affected integration and whether the app can safely continue.

## Testing Expectations

- Add tests for blocs, cubits, and other state units when they branch on business logic.
- Widget tests should cover important UI state transitions, not just static rendering.
- Shared design-system widgets should have focused tests when behavior or theming logic is non-trivial.
- Serialization and codegen-backed models should be validated when changing API contracts or persistence assumptions.
- Startup and environment-sensitive flows should have smoke coverage when changes affect initialization order or platform behavior.
- Analytics and vendor wrappers should be tested when they transform event payloads, merge identity state, or gate behavior by platform or environment.

## Dependency Rules

- Prefer the packages already established in the app architecture before adding another overlapping solution.
- New dependencies must fit the existing style for:
  - state management
  - networking
  - dependency injection
  - analytics
  - serialization
- Do not add a package that bypasses the existing design system or startup architecture without team agreement.
- Vendor SDKs should stay wrapped behind local utilities so feature code is not coupled directly to each package API.
- If a dependency requires invasive platform setup, document the owning integration and test path before merging.

## Performance Guidance

- Keep widget rebuild scope tight. Large screens with dashboards, charts, and animated sections should not rebuild unnecessarily.
- Avoid expensive synchronous work during startup unless it is required to establish a safe app state.
- Lazy-initialize optional integrations and heavy tooling when the environment and feature flags allow it.
- Be cautious with large lists, charts, and animated dashboards. Prefer pagination, virtualization, or segmented state updates where appropriate.
- Avoid repeated secure-storage, env, or shared-preferences reads inside hot UI paths when a cached value is sufficient and safe.
- Generated model conversions and network parsing should be efficient and centralized rather than repeated ad hoc in widgets.

## Forbidden Patterns

- Business logic embedded directly inside widget trees or `build` methods
- Direct vendor SDK calls scattered through feature widgets when a utility or manager already exists or should exist
- Checking `null` everywhere as a substitute for modeling state explicitly
- Logging secrets, OTPs, device tokens, or user-sensitive documents
- Editing generated files by hand
- Introducing a second state-management style for a single feature without a clear migration plan

