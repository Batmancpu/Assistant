# Friday device acceptance

Target Oppo Reno 10 5G, ColorOS 15, Android 15, ARM64. CI verifies unit regressions and actual signed download contents. Physical-device measurements remain pending.

| Area | Installed behavior and remaining physical checks |
|---|---|
| Clean offline installation | The APK includes the pinned ASR and Hey Friday packs. Install just this APK, enter airplane mode and open Friday. Verify streaming extraction, native silence smoke initialization, interrupted/low-storage recovery, compatible upgrades and preservation of personal data. |
| Voice sessions | A semantic/stability gate supplements the native acoustic endpoint. Check natural pauses, incomplete and corrected phrases, actual speech-end to dispatch, unknown-command rejection, and Indian English accuracy. Exact Settings and optionally app-owned timers can dispatch from manual capture; background never executes. |
| Background wake and cutout | Explicit microphone foreground trial starts when visibly requested. Confirm hardware/OS limits, legal background operation, keyguard behavior, reboot OFF persistence, one mic owner, screen-off behavior and continuous wake/command timing. The lens stays below the protected area and the native Android assistant is the global fallback. |
| Timer and reminder UX | Test stable identity, edits/cancel, reboot, time-zone changes, private display and exact versus inexact delivery under Doze. |
| Communication and hardware controls | Confirm physical destination tap, optional cancellation-only recognition, actual provider routes, media notification-access behavior, camera conflicts and settings permission denial. |
| Learning | Verify twenty practice and held-out trials, compare thresholds against real positive/negative speech, reset and app/model update behavior. Portable files carry encrypted aggregate practice only. No claim of pronunciation adaptation. |
| Performance | Measure p50/p95/p99, accuracy and false activations, wake feedback, total/peak PSS, matched 24h battery, 72h survival and gaming interference. CI supplies none of these physical measurements. |

See About Friday → Device checks and Copy diagnostic report. Diagnostics contain no recordings, transcripts, names, contact numbers or message text.
