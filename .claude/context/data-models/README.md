# Data Models

Sā has no server-side persistence. Its "data models" are the **binary wire messages**
exchanged over BLE, plus any local on-device state (paired-device identities and keys
— see `plan.md` open questions).

Conventions:
- Wire messages use a compact binary layout (fixed-width fields, length-prefixed
  variable data), not JSON.
- "Invariants" capture TTL handling, signature scope, sequence-number staleness, and
  delivery guarantees.

Docs:
- [messages.md](./messages.md) — the four wire message formats and their invariants

Related:
- [`../services/app.md`](../services/app.md) — layer ownership
- [`../../../plan.md`](../../../plan.md) — full design document
