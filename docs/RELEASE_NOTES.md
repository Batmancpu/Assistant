Friday v0.0.31 — microphone priority and wake-command handoff

- Manual listening and system assistant activation now both revoke the previous wake action session, stop background capture and wait for its kernel microphone lease to release before opening a recorder. If the previous hands-free trial was actually running, successful manual cleanup can resume it with a fresh one-shot permit. Hard OFF, explicit stop, missing permissions, calls, foreground loss or failed cleanup prevent resume.
- Speech-end detection uses bounded, DC-corrected frame RMS instead of a single peak sample while retaining native endpoint and stable final grammar requirements.
- Native KWS plus exact independently decoded standalone wake and stable silence can enter a fresh command stream. No-pause full-wake recognition is still supported. Personal acoustic-only wake remains preview-only; the direct trial is still limited to verified timers and brightness.
- Thin APK: compatible models are retained, no model weights included. Full installer v0.0.29 and recovery ZIPs in v0.0.30 remain available.

Automated tests do not establish ColorOS microphone routing, physical recognition accuracy, false-wake rate or external-app coexistence.