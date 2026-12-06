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

## v0.0.32 focused repair acceptance (physical results pending)
- Upgrade from v0.0.29 or newer without uninstall/clear data. Confirm both models ready and personal enrollment retained. Separately test fresh thin installation with both v0.0.30 recovery ZIPs when practical.
- With background wake trial running, press Start listening; verify manual capture acquires lease and reports audio, then previous trial resumes after safe cleanup. Turn Friday OFF during handoff and verify no restart.
- Awake/unlocked: test native wake plus timer/brightness both with a deliberate pause and without a pause. Personal acoustic-only wake is still preview-only. Confirm actual timer/readback, not just recognition, and reject negated/unknown commands.
- Start brrBoard dictation, camera video, a call and a voice recorder individually while wake trial runs. Check microphone yield, uninterrupted external recording, automatic resume after external capture ends, no stale commands. Record yield/resume counts and any Android silencing/lease issues. No simultaneous capture or authenticated keyboard IPC is claimed.
- Copy full content-free diagnostics; measure real accuracy, battery, latency and PSS before broadening automatic task execution. Do not publish owner audio or transcripts.


## v0.0.34 coordinated microphone acceptance
Install matching brrBoard and Friday updates in place; retain both apps' previously provisioned model packs. Enable Friday wake trial, invoke brrBoard dictation, verify release acknowledgment, uninterrupted dictation and wake restoration after actual capture ends. Repeat stop, cancel, IME dismissal, keyboard process loss and hard OFF. Confirm other apps retain ordinary Android arbitration. Test personal wake review and explicitly enabled bounded automatic timer/brightness, including stale or negative commands. No physical evidence from CI.

## v0.0.38 awake-only acceptance
- Enable wake once on the unlocked phone. Lock immediately during keyword capture, ASR, model verification, warm ASR retention, pending command review and brrBoard handover; confirm microphone indicator clears, no native wake/ASR resource stays active, no stale command runs. Turn screen on without unlocking: no capture. Unlock: verify allowed wake resumes; hard OFF and manual stop persist through unlock and process death. Measure actual PSS/CPU while locked; Android-bound lightweight service residency is separate.
- Test ordinary and rapid lock/unlock, app process death, FGS redelivery, model corruption and offline recovery. Verify correct command outcomes, timer/reminder delivery after permission restoration, and explicit physical review for communication/handoffs. Verify keyboard fail-closed timeout, normal no-peer capture, lease expiry and repeated hardware recovery. Full v0.0.35 remains the bootstrap; thin v0.0.38 retains installed weights. CI is not physical acceptance.
