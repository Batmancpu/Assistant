Friday v0.0.32 — cooperative microphone recovery

- The explicitly enabled foreground wake service yields on Android audio-mode changes, own-recorder silencing and observed concurrent recording. It releases the microphone, kernel lease, native models and all pending recognition evidence before waiting.
- While paused, a coalesced recording/mode callback and bounded slow availability check allow it to reopen only after Android reports normal audio mode and no active recording sessions. Repeated collisions back off; hard OFF, explicit stop, permission revocation, thermal and memory limits remain terminal. No background foreground-service launch, new permissions, package identity logging or raw audio persistence.
- Diagnostics distinguish microphone yields and resumes. Old pending direct actions also check normal audio mode in the main-process receiver.
- Thin update: no unchanged weights; full installer v0.0.29 and separate recovery ZIPs v0.0.30.

This is cooperative Android API recovery, not guaranteed simultaneous recording or a dedicated brrBoard IPC handshake. ColorOS behavior with the keyboard, calls and camera still needs physical verification.