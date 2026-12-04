# Friday device acceptance — v0.0.25 repair candidate

Target Oppo Reno 10 5G, ColorOS 15, Android 15, ARM64. Automated build, unit/logic integration and signed asset checks are not physical device acceptance. Use About Friday → Device checks and Copy privacy-safe diagnostic report.

| Area | Physical acceptance still required |
|---|---|
| Installation and migration | Update from v0.0.24 without clearing data; cold offline installation with both packs; confirm no app biometric screen, installed model and encrypted data preservation, interruption and storage recovery. |
| Setup and role | Live grant detection, denied permissions, optional skips, settings return, selected role versus active service, ColorOS public settings fallback. |
| Live recognition | Ten prompted utterances, one Start, actual text and independent wake hit/miss count; 20 practice + 10 held-out calibration, positive/negative examples, quiet and fast speech. No neural retraining claimed. |
| Native assistant | System gesture/push-to-talk and repeated invocation, actual foreground command task, cancellation, no new capture when locked or OFF. General Android dictation and verified global camera overlay are not implemented. |
| Direct controls | While unlocked, test manual/native activation and explicitly enabled wake trial: five-minute timer exactly once, brightness up/down with adaptive brightness off, manual calculation. Check notifications and exact alarm access; validate actual settings readback and timer delivery. Unknown, clipped, negated, partial and duplicate commands must not execute. |
| Background and contention | No-pause wake-to-command, missed/false wake, temporary empty reads, dead recorder recovery, call and microphone silencing, Bluetooth, brrBoard, camera, screen lock, thermal/memory pressure, OFF persistence and reboot. Wake trial is not a certified always-on assistant. |
| Communication and learning | Physical destination confirmation, cancel-only voice review, existing encrypted practice/reminders and threshold preservation. |
| Performance | Measure actual p50/p95/p99, false wakes/hour, command accuracy, total and peak PSS, matched 24h battery, 72h survival, gaming and feedback echo. |

No physical or native recorded-speech corpus acceptance result is claimed. The automated integration test uses simulated recognition results, production logic and timer ledger, not actual speech decoding or Android hardware action. Do not treat a green workflow as proof of wake accuracy. No private speech/test corpus is stored in the public repository.