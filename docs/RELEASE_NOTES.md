Friday v0.0.26 — persistent full diagnostics

Use Friday normally. After a failed wake, command, training or system-assistant invocation, open Friday and tap Copy full diagnostics & logs at the bottom of the main screen or setup. Paste the copied report into your troubleshooting chat.

- Persistent, bounded local history across launches and app processes, including setup, permission and lifecycle transitions, native assistant activation, model/recorder initialization, audio read counts, microphone activity, ASR/KWS decode counters, endpoint decisions, wake handover, training and restricted action authorization/outcomes.
- Recent Android historical process exits, including app crash/termination reasons when Android makes them available. No raw system log, trace file or exception message.
- 64 KiB rotating recent history, asynchronous bounded writes, schema-validated explicit clipboard export. No recording, transcript, contact, notification content, exact command values, identifying data, Internet permission or telemetry. Older events rotate out, abrupt kills may lose queued events.
- No change to recognition thresholds, command authority, biometric removal, approved artwork, original signer or both bundled offline models.

The previous report establishes capture with no result, not the exact root cause. This is a diagnostic update, not a claim that recognition is fixed. Physical operation remains unverified.