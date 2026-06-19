# Internal API Surface

No public HTTP API. This catalogs the **planned Kotlin interfaces** each layer exposes
to the rest of the app. No implementations exist yet (initial scaffold only); this
doc is the intended contract surface to fill in as layers are built.

Base package: `com.rajmaharjan`

| Layer | Package | Exposes (planned) |
| --- | --- | --- |
| BLE Communication | `ble` | scan/advertise, connect/disconnect, send/receive raw bytes per peer |
| Connection Manager | `connection` | connected-peer set, RSSI, auto-reconnect callbacks |
| Routing Engine | `routing` | next-hop lookup, announcement build/apply, TTL + route expiry |
| Channel Manager | `channel` | subscribe/unsubscribe, play-vs-relay decision per packet |
| Security | `security` | keypair gen/load, key exchange, sign(payload), verify(packet) |
| Audio | `audio` | capture stream, compress/decompress, playback |
| Serialization | `serialization` | encode/decode for each wire message in `data-models/messages.md` |

Conventions (to establish as code lands):
- Suspending functions / Flows for async BLE and audio streams.
- Layers depend inward through interfaces, not concrete classes.
- The serialization layer is the only place that knows the binary wire layout.
