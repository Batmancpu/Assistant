Friday v0.0.34 — explicit keyboard microphone coordination

- Adds a runtime-only, permission-gated microphone handoff receiver while background wake is enabled. Android 14+ shared sender identity, exact installed keyboard UID and selected IME are checked; no exported manifest endpoint, service cold start, new permission or user data transfer.
- The keyboard gets an acknowledgement only after Friday releases its recorder and kernel lease. A session-owned short lease blocks wake capture during keyboard recording; renewal, matching release and monotonic expiry handle cancellation or keyboard process loss. Generic OS contention handling remains for all other apps and older clients.
- All v0.0.33 bounded wake-to-action improvements are preserved, with compatible models retained and the original signer. Thin update.

A compatible brrBoard client is required for the explicit protocol. Device microphone behavior, actual latency and recognition remain physical acceptance tests.