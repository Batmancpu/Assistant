Friday v0.0.38 — integrity and recovery

- Wake capture and inference stop when the screen is off or locked. A boot-scoped revocable ticket allows Android to restart an unexpectedly killed service only when awake and authorized; no screen-off polling.
- Model checks run off the UI thread. Full APKs can repair present-but-corrupted models; thin releases expose matching recovery ZIP import. Cancellation and rollback preserve the previous files, and the kernel microphone lease protects active native readers.
- A real native wake hit can recover a valid command after a short mistranscribed prefix, for confirmation only. Optional ready cue uses existing approved sound and respects audio settings.
- Retain undelivered timer/reminder records; reconcile on permission grants, app update and foreground resume. Diagnostics distinguish live service from historical state.
- All v0.0.36–37 changes preserved. Thin update with v0.0.35 full installer and matching recovery packs. Real device acceptance still pending.