# API Catalogs

Sā exposes no network HTTP API. Its "API surface" is the set of **internal layer
interfaces** (Kotlin) each module presents to the rest of the app, and the BLE GATT
characteristics used on the wire.

How to read these:
- Interfaces are grouped by owning layer (see [`../services/app.md`](../services/app.md)).
- The wire-level message shapes are documented under
  [`../data-models/`](../data-models/), not here.

Catalogs:
- [internal-api.md](./internal-api.md) — per-layer Kotlin interface surface (planned)
