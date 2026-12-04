# FRIDAY — COMPLETE PHASE 2 MASTER IMPLEMENTATION DIRECTIVE

This is the complete Phase 2 contract and supersedes the previous prompt and scheduling requirement.

Authorization is GO. Begin immediately. Implement, test, repair and publish autonomously. Do not schedule this assignment again or seek routine approvals.

Repository Batmancpu/Assistant, branch main. Application Friday by Mangaloads. Application ID com.mangoloads.siri. Wake phrase Hey Friday. Target Oppo Reno 10 5G, ColorOS 15, Android 15, MediaTek Dimensity 7050, ARM64. Distribute via ordinary GitHub Releases for Obtainium.

## 1. Mandatory initialization

Read AGENTS.md, PROJECT_CONTEXT.md, docs/FRIDAY_MASTER_IMPLEMENTATION.md, docs/ENGINEERING.md, docs/MODELS.md, docs/DEVICE_ACCEPTANCE.md, and relevant implementation and release checkpoints completely.

Verified Phase 1 baseline: v0.0.12, runtime source 6c652b4e82f5bbe7cdc4badcadff3fcc46e66991, handover 3fc65bb6e53471a0b3009a1f358bd4afc399d0eb, successful workflow 47178930459, APK 35,754,254 bytes, signer SHA-256 67c53c0e72d091de77440126a1ffcc6e6759f8c8c80ea8754bfe2be283cec70c.

Check live repository before proceeding. Save this directive in docs/FRIDAY_PHASE_2.md and link it from AGENTS.md and PROJECT_CONTEXT.md after establishing write ownership. Start from actual implementation and preserve completed work.

## 2. Correct incomplete Phase 1 functionality

Audit and resolve disabled always-on wake, missing dedicated recognition worker, app-only cutout touch, incomplete acoustic personalization, practice counts without recognition adaptation, unnecessary confirmation for core commands, missing media and hardware controls, missing reminders and timer management, incomplete profile portability, and separate model provisioning. Successful milestone builds do not establish full functionality. Continue independently testable eligible work when physical testing is unavailable. Do not bypass Android restrictions.

## 3. Independent architectural audit

Investigate deeply before adding features. Challenge the architecture, identify mistakes, gaps, inefficiencies, unnecessary restrictions and regressions. Research official Android APIs, upstream recognizer documentation and published voice-assistant research. Audit wake detection, capture, pre-roll, echo, wake-to-command transition, VAD, endpointing, confidence, interpretation, contextual follow-ups, correction, cancellation, execution integrity, result verification, personalization, resource management, background reliability, security/privacy and update compatibility. Identify further omissions, classify severity and address systematically.

## 4. Permanent product constraints

Friday is a specialized personal device assistant. Preserve offline processing, English including Indian English, zero INTERNET permission, native Android, ARM64, low latency, low standby power/CPU, local privacy, deterministic execution, original signer, package and biometrics. No general-purpose LLM, cloud ASR, telemetry, root, Shizuku dependency, general conversation, jokes, general knowledge, arbitrary accessibility automation, unauthorized messaging or unnecessary duplicate models. Prefer specialized algorithms.

## 5. Production always-on Hey Friday

Use supported native assistant lifecycle. Where supported keep lightweight KWS in standby, activate ASR only when needed, separate heavy worker, and maintain a single microphone owner. Handle service recreation, permission changes, microphone privacy, keyguard, supported background operation, reboot and process death. Investigate ColorOS restrictions. Claim hardware hotword only if genuinely accessible. Optimize software KWS. Keep full ASR out of standby unless evidence warrants it. Show accurate availability based on real microphone access.

## 6. Quick Settings hard OFF and resource arbitration

OFF stops KWS and mic, cancels pending recognition/confirmations, releases inference resources, stops worker where possible, persists OFF and prevents automatic reactivation. ON restores intended functionality only when permitted. A small system-bound service may remain. Handle brrBoard, phone and WhatsApp calls, camera, Bluetooth, concurrent audio capture, games, thermal and memory pressure and battery restrictions. Avoid aggressive polling, unbounded wake locks and broad surveillance.

## 7. Gapless wake-to-command audio

Support continuous speech such as “Hey Friday, set a timer for twenty minutes.” Use a single capture stream, bounded pre-roll, accurate timestamps and token boundaries, gapless handover, preserve first command phoneme, exclude wake audio, generation-scoped sessions, stale callback rejection and exactly-once terminal execution. Investigate the approximate existing boundary. Test rapid, continuous, quiet, noisy and distance-varied input. Synthetic-only tests do not establish physical gapless operation.

## 8. Semantic and acoustic speech-completion detection

Combine partial ASR, VAD, acoustic endings, recognition stability, semantic completion, required arguments, sentence-ending characteristics where available, personalized pauses/rhythm and likelihood of more speech. “Set a timer for” and “Set a timer for twenty” remain open. A complete “set a timer for twenty minutes” still needs acoustic and stability evidence. Handle hesitation, natural pauses, speed, names, numbers, units, negation, corrections, modifiers, compounds and incomplete input. A temporarily valid partial cannot execute. Experiment with trailing silence of 150–250 ms simple, 250–350 ms numeric, 400–700 ms complex and 700–1,500 ms dictation. Benchmark against baseline. A small learned endpointer needs measured gains and verified rights. No LLM.

## 9. Speculative command preparation

During streaming, prepare safe app candidates, structure, parameter checks, expressions, timer configurations and execution routes without side effects. Only a validated final instruction can execute. Measure from actual speech end to endpoint, endpoint to dispatch, dispatch to provider response and provider response to visible outcome. Target p95 speech-end-to-dispatch at most 500 ms where achievable. Do not hide latency behind animation.

## 10. Contextual instructions and self-correction

Use minimal ephemeral typed, expiring context with stable action identity, without transcripts or private conversation. Support “Actually, make it thirty,” “Add five minutes,” “Cancel that,” and “Make it louder” when tied to an unambiguous target. “Set a timer for twenty minutes, actually thirty minutes” creates a single thirty-minute timer. Post-execution corrections are validated new transactions. Clarify or reject ambiguity. No LLM.

## 11. Transactional timers and reminders

Investigate exact modification in the target Clock. There is no universal timer-edit assumption. Implement Friday-owned timers when external editing is unreliable. Support create, modify, add/subtract time, pause/resume, cancel, multiple timers, accurate countdowns, stable IDs, transactional replacement, process-death recovery, reboot and Android alarm/notification restrictions. No duplicates or cancellation of unrelated timers. Verify the actual original external timer before replacing it. Add reminders with date, time, content, notification, edit and cancel, including clock/time-zone changes. Show accurate timer and reminder cards.

## 12. Native command execution and capability completion

Investigate and implement supported app launches, settings, playback/pause/resume/next/previous, brightness, volume, ringer, flashlight, rotation, timers, alarms and reminders. Use supported APIs, least permissions, and direct execution for harmless validated commands where evidence permits. Reject unknown, ambiguous, incomplete, low-confidence and truncated commands. Report a handoff as requested, handle denial/unavailable providers, and retain restrictions on mobile data, destructive actions and arbitrary automation.

## 13. Voice cancellation and interruption

Cancellation has priority. “Hey Friday, cancel” invalidates a pending call/card. During a bounded active confirmation listen for Cancel, Never mind or Stop as appropriate. Invalidate recognition, speculation, pending actions and controls and reject stale callbacks. Speech cannot authorize outgoing communication. Preserve physical confirmation at destination, with no automatic Send or accessibility automation. Biometrics guard access and sensitive settings rather than every harmless command.

## 14. Deterministic mathematical intelligence

Use a lightweight native evaluator for arithmetic, decimals, negative numbers, percentages, discounts, operator precedence, common offline unit conversions and time calculations. Examples: twelve times fifty = 600, fifty times sixteen = 800, two hundred divided by eight = 25, eighteen percent of fifteen hundred = 270. Reject ambiguity, invalid syntax, overflow, divide-by-zero and excessive input. Show actual expression and result in a compact card. No neural arithmetic, live currency or general questions.

## 15. Original startup and dismissal sounds

Create original restrained activation, end/dismissal, acknowledgment, cancellation and error cues, inspired by functional behavior without copying proprietary sounds. Prefer about 80–150 ms, native lightweight playback, immediate nonblocking feedback, proper routing, and cleanup. Respect silent/DND, ongoing calls and music. Avoid clipping and self-triggering. Separate sound toggle. Optional tiny original “Done,” “Changed,” “Cancelled,” “On it,” “Try again” and “Which one?” acknowledgements, without a TTS model.

## 16. Native haptic feedback

Provide distinct brief wake, manual activation, completion, cancellation and error feedback coordinated with cues and visuals. Honor device/system settings and independent haptics toggle. Deduplicate repeated callbacks. Feedback must never delay execution.

## 17. Revised visual direction — camera black hole

Preserve dark obsidian, silver translucent, blue/white/warm gold volumetric glass launcher identity. Replace runtime floating orb with subtle front-camera black-hole activation, naturally black aperture, curved asymmetric gravitational-lensing rim, restrained accretion motion and soft directional highlights. No large runtime orb, screen capture/distortion, heavy 3D, video loops, particles or needless GPU work. Lightweight Canvas/shader or equivalent.

## 18. Black-hole animation states

Idle invisible with no rendering. Activation bends light around the aperture synchronized with sound/haptics. Listening circulates blue-white light with bounded audio response. Processing concentrates restrained violet-blue. Confirmation glows warm. Success sends a moving emerald/cyan wave. Cancellation contracts/fades. Error pulses amber/coral. Dismissal contracts toward aperture or safe fallback. Continuous transitions without artificial delays. Target 60 FPS where supported with reduced-motion and thermal fallbacks.

## 19. Global camera activation and Fluid Cloud coexistence

Investigate legitimate global near-cutout tapping. Aperture is physically not a touch sensor. Preserve downward swipe, Fluid Cloud, status bar, notification shade, privacy indicators, other apps and gestures. No root, bypass, broad accessibility or invisible interception. Use nearest safe fallback below the system region when exact touch or Fluid Cloud occupancy is unavailable. Provide native assistant invocation. Do not label app-only touch as global.

## 20. Interactive glass cards

Give native translucent rounded glass surfaces illuminated borders, supported blur or efficient translucent fallback, compact legible text, integrated buttons and smooth expansion/dismissal. Show actual states. Timer cards include live count, modify/cancel. Reminder cards include content/date/time and supported edit/undo. Communication cards show exact recipient, channel, exact draft, red Cancel and distinct Call/Continue/Open Draft. Place below safe camera area and preserve privacy indicators and Fluid Cloud. Voice cancellation works during confirmation. Drafted does not mean sent.

## 21. Genuine personalized voice intelligence

Go beyond practice stats. Implement justified bounded adaptations with 20 initial wake samples and independent held-out validation, personalized wake calibration, pronunciation, frequent vocabulary, rhythm and explicit corrections. Drills for normal/fast/slow/soft/noisy conditions and real verified difficulties. Investigate vocabulary boosting and lightweight acoustic calibration. Do not describe practice counts as neural fine-tuning or retrain the full model from a handful of samples. Keep only improvements proven on independent validation without unacceptable false activations, reversible and locally encrypted, independently versioned. Retain portable learning across model changes and re-embed or re-enroll where needed. Future approved phrase changes repeat full enrollment without erasing unrelated learning. Optional explicitly consented encrypted labeled clips only, never ordinary background conversations.

## 22. Critical final self-contained installation

The owner installs only the last APK from this assignment. Bundle production ASR encoder/decoder/joiner, vocab/tokens, KWS, Hey Friday keywords, feature-extraction config and metadata, native inference libraries, all truly necessary supporting resources and licensing. No experimental duplicates. A clean device needs no earlier APK, separate model installation, ZIP import, companion app, download or Internet. Ordinary Android permissions, assistant role, biometrics and voice enrollment are acceptable. This supersedes thin-only final APK instructions.

## 23. Automatic provisioning and future thin updates

On first launch stream embedded models into persistent private non-cache storage. Verify exact sizes, SHA-256, versioned manifests and runtime/token compatibility, check space, install atomically, recover interruptions, retry safely, smoke initialize and preserve last known good. Indicate ready only after success, reuse compatible files, preserve personal learning. Subsequent compatible updates after installation/launch omit unchanged weights; config/animation/UI/bug fixes do not regenerate weights. Retain an accessible compatible signed recovery APK. Handle skipped bootstrap, cleared data, uninstall and fresh install without assuming future APKs can read replaced assets. Keep Obtainium selection unambiguous.

## 24. Performance targets and validation

Targets are PSS preferably <200 MB, hard 500 MB, wake feedback about 200 ms, p95 speech-end-to-dispatch about 500 ms, 99% supported-command exact accuracy, minimal false activations and standby resources, matched 24h battery increase <3 percentage points, 72h background survival, no material gaming effect and reliable mic arbitration. Measure where possible, never fabricate physical data, benchmark replacement models with comparable inputs and keep fastest accurate verified option within safety/resource bounds.

## 25. Comprehensive testing

Test clean offline install, automatic provisioning, corrupt/missing files, interruption, low storage, compatibility, thin upgrades, profile retention, wake/no-pause capture, endpoint/pauses/correction/negation/incomplete input, duplicate prevention, context, timers/reminders, voice cancellation, maths, echo/self-trigger, haptic consistency, animation lifecycle, gestures, mic contention, background lifecycle, hard OFF, biometrics, denied permissions, process death, security, signer and no INTERNET. Separate unit, integration, simulated and physical results. Document precise pending hardware tests, keep unsafe functions gated, and continue independent work.

## 26. Autonomous repair, release and documentation

Use small checkpoints. Inspect live state; implement; test; commit on correct parent; run CI; poll exact run continuously; inspect actual failures; diagnose and fix; rerun and poll to success; verify signed releases where applicable; update context; continue automatically. One writer, no force push or overwrite, no routine approvals, and no weakening of tests/security/rights/signing. PROJECT_CONTEXT and detailed checkpoints must record exact commits, decisions/gaps, failed approaches, run failures and repairs, tests, model versions/hashes, releases and sizes, signature, physical gaps and exact continuation. A fresh agent can resume with GO.

## 27. Final signed publication and delivery

Final APK is self-contained, using existing Actions, secrets and pinned signer, increasing versionCodes, com.mangoloads.siri, ARM64, ordinary draft=false/prerelease=false GitHub Release with actual Obtainium APK. Never artifact-only or final thin APK. Redownload and verify integrity, SHA-256, signer, package, version, ABI, all included production model bytes/hashes, licensing, permission allowlist, absence of INTERNET and exact tag/source. Preserve historical releases.

Final report covers completed checkpoints, successful workflow links, direct self-contained APK link and bytes, included model inventory, original signing continuity, no earlier APK/manual import, limitations and unavoidable device setup/testing. If interrupted, record the precise verified continuation. Intended experience is one APK followed by ordinary Android setup and enrollment, with future lightweight updates preserving the models and learning.
