# Audit repair status — 6 December 2026

Owner contract: Friday must not listen, infer or execute voice commands while display is off or device/keyguard locked. When explicitly enabled it may resume on unlock. Hard OFF persists. Android-bound lightweight system service and existing scheduled alarm delivery are not claimed to be zero-residency or zero OS work.

Verified releases: Friday v0.0.36 (47623629719), v0.0.37 (47624278153), v0.0.38 (47625162246), brrBoard v1.0.466 (47623727034). All signed release workflows succeeded. v0.0.35 full installer unchanged. No physical validation of this set yet.

| Audit IDs | Disposition |
|---|---|
| F01, F24 | Owner-confirmed awake-only behavior; stopped wake FGS rather than running locked. |
| F02, F03, F04, F05, F06 | Expanded typed native routing and reviewed handoffs, tile activation, authorized awake-only service redelivery, optional approved sound, bounded recovery. Physical behavior pending. |
| F07, F10, F12, F14, F15 | Corrected calibration result/threshold selection, training release restoration and reset, native KWS mismatched-prefix review-only recovery. |
| F08, F09, F11, F13 | Personal-only no-pause detection, independent verification of prompted labels, broader false-wake corpus and automatic supervised adaptation remain open. Existing enrollment is preserved; no unverified ambient adaptation. |
| F16, F17, F18, F20, F22, F23 | Keyboard handover fails closed, manual/training restoration improved, bounded queue recovery, cancellable verification/cache, revoked session tickets, worker cleanup. Physical contention/race tests pending. |
| F19, F21 | Cooperative protocol covers wake service; dedicated handshake for all explicit foreground capture paths and OEM behavior remain open. |
| F25, F26, F30 | Brief awake-only ASR reuse, model verification cache across wake attempts, less frequent heartbeat persistence. |
| F27–F29, F31–F33 | Additional inference/allocations and enrollment costs remain measurement targets; no gaming or battery claims without matched physical tests. |
| F34–F37 | Retain due alerts when notification submission unavailable; permission grant/update/foreground reconciliation and failure diagnostics. Delivery enqueue is not proof of audible alert; OS exact-alarm revocation limits remain. |
| F38, F39, F40, F41 | Expanded exact grammar, chooser for ambiguous labels, distinguish submitted hardware requests from confirmed changes, timer follow-up routing. Some asynchronous hardware effects still not directly verifiable. |
| F42–F47 | Cancellable off-main verification, corrupt-file recovery UI, transactional replacement/rollback, smaller wake-pack space check, linkage errors handled, kernel lease coordination. Physical model import and activity/process race tests pending. |
| F48 | Personal acoustic recognition deliberately not an authentication factor. |
| F49 | Pending command remains RAM-only and expires/fails closed on process death; do not persist private command data merely to restore it. |
| F50–F53 | Notification body not execution, tile indicates desired state vs actual service, distinct validation results and boot/live diagnostics. |
| F54 | System RecognitionService is intentionally not offered as third-party dictation; Friday's own recognition path is separate. |
| F55 | Optional approved wake cue and notifications; no unauthorized overlay or new haptic permission. Full background visual treatment remains UI-design/device work. |

Do not claim all 55 findings are fixed, or that automated tests establish physical reliability. Continue only from current exact main and preserve installed user data, offline models, certificate, and owner awake-only policy.
