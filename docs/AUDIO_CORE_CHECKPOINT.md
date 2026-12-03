# Audio-core checkpoint A — foreground safety foundation

Starting source 87226939701d1e30555dd1200e464d4e4b3d8e75; ownership claim 828ba5651876e54ac86d038e546efbd27a211fdb. Concurrent owner-policy commit 8dc4aaaf5fa21f7577f31a392b13f6ea7cbb7bb3 was preserved; first prepared object eb7c2c2a62e8318fe478d2dcfeda12a13bc31e1d was not attached to main after the branch moved. Recreated source batch on the new exact parent. The commit adding this document is the source batch (resolve with git log -- docs/AUDIO_CORE_CHECKPOINT.md). Agent 2 remains read-only.

## Actual changes
- AudioCore.kt: pure generation-scoped lifecycle, typed *preview* only, fixed-capacity sample ring, ASR/KWS interfaces, internal temporary phrase "amber orbit" (not approved or enabled). No execution token or dispatcher.
- MainActivity.kt: shared process-local microphone ownership, bounded foreground nonblocking reads with 8 ms idle wait only while capturing, frame reuse, cancel/stop invalidation, microphone release before ASR teardown, call-mode and own recording-silenced callbacks, no raw transcript shown/copied, explicit copy of content-free timing and state diagnostics. This is still foreground-only; not a background worker or process-hard-OFF implementation.
- StreamingSpeech.kt: streaming interface, idempotent native release, conservative 600 ms trailing-silence rule, no forced result at 12-second capture deadline. This deliberately prioritizes conservative endpointing over the unmeasured 500 ms target; tune against actual negative corpus. Cold initialization still occurs for each manual session.
- AudioCoreTest.kt: disabled/permission, lifecycle, stale/duplicate/partial result, cancellation, errors, unsupported text, sample-ring overflow/clear tests. Tests are written, not passed until exact-SHA CI confirms.
- No manifest permission, dependency, signing secret, version, workflow or device-action change.

## Research decisions / provenance
See docs/MODELS.md for pinned existing ASR hashes and candidate evidence. No new weights fetched or redistributed; no model winner. Android selected VoiceInteractionService is kept alive by system; heavy session operations belong in separate process. While-in-use microphone FGS constraints apply; qualifying voice-interaction services have exemptions, not a universal background permission. Android audio sharing can silence capture and phone calls take priority. Sources:
- https://developer.android.com/reference/android/service/voice/VoiceInteractionService
- https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- https://developer.android.com/media/platform/sharing-audio-input
- https://developer.android.com/about/versions/15/changes/foreground-service-types

## Verification and blockers
Baseline workflow 47147616139 and starting SHA workflow 47154497038 passed. Docs workflow 47154430848 cancelled, superseded by newer successful docs workflow. Repository release list empty at initial audit. Ownership claim run 47156232295 in progress at check. Local environment cannot resolve github.com, no Android SDK/Gradle available there; GitHub Actions is the build path. No physical device accessible in this session. No new model/license approval, signed APK or device performance claims. No secrets read. The 600 ms silence threshold is not actual speech-end latency measurement. Ring/interface are not yet wired to a wake detector, and unverified previews must never become actions.

## Next eligible implementation step
Poll exact source SHA CI, fix any compile/test failures, then pin KWS candidate archive digest + provenance/notices (verify model card and archive directly), implement real dedicated KWS and no-pause handoff using sample-indexed pre-roll, comparative identical-input benchmark and Moonshine adapter, then native assistant/session/worker IPC, persisted hard disable and resource arbitration, signed benchmark gate and physical checks. Under latest owner policy, finish and verify B1 signed foreground benchmark first, then explicitly hand off B2 to Agent 2; KWS and background worker follow in later coordinated batches. Agent 2 remains read-only until B1 handoff. No production release with unverified rights or physical claims.
