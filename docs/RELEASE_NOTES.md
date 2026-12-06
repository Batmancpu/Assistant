Friday v0.0.33 — complete bounded wake-to-action flow

- Validated personal wake + stable complete command now produces a real actionable confirmation notification instead of silently discarding the command. Explicit optional personal hands-free setting enables automatic timers and brightness only, subject to the existing global direct-action switch and live guards. This is not voice authentication.
- Native independently verified wake remains direct-capable. A short mistranscribed isolated native wake can enter a fresh command stream after stable acoustic endpoint; this fallback always requires review. No arbitrary ASR alias grants direct authority.
- Main process enforces direct-action preferences for all background requests. Confirmation is immutable, one-use, expires in 20 seconds, requires current session and live executor checks; OFF, reset or a new session invalidate old confirmation. Only allowlisted typed commands cross processes, never transcript/audio.
- Repeated service start does not change an active worker's session. No model, runtime, signer, permissions, UI identity or network changes. Thin compatible update.

Physical recognition, command and microphone coexistence tests remain necessary. Other tasks beyond timers and brightness are not automatically executed from background.