# context

Root context for the Sā repository (single Android/Kotlin app — BLE mesh intercom).

Suggested usage:

- Start with [`../../plan.md`](../../plan.md) — the full design document
- Use `agentic-framework-flow.md` to see how intake, routing, implementation,
  escalation, and review fit together
- Read [`services/app.md`](./services/app.md) for the app module + layer architecture
- Use [`data-models/`](./data-models/) for the binary wire message formats
- Use [`api-catalogs/`](./api-catalogs/) for the internal per-layer interface surface
- Use [`integrations/`](./integrations/) for Android BLE / permissions / audio notes
- Use [`repomix/`](./repomix/) for a generated code-and-config pack of the `app` module

This root `.claude/context` complements, but does not replace, the design document and
the live code.
