# Friday reliability execution status

## Baseline

- Main at 125b915c2042c4eba148e55dbbb4425c53170595 before implementation. Clean checkout.
- Latest public release v0.0.39, 100816412-byte ARM64 APK, SHA-256 cc0603f3a79b8541e2dd3499df658b7005ddb4d57ab518e51e7896639addec47. Signer pin remains in scripts/release-env.sh.
- Baseline source bde6eaab4412b82cd1412acc8857566cd297b927 passed Actions 49528695381. Documentation runs 50463667928 and 50463825680 succeeded. No active run in the recent five-run snapshot.
- Existing full installer is approximately 96.1 MiB. Installed size, real-device PSS, power and latency are unmeasured here.

## Checkpoints

| Task | State | Evidence / remaining |
| --- | --- | --- |
| R0 | Partial | Baseline and workflow inspected; exact physical state unavailable. |
| R1 | Partial | Host Sherpa/Vosk synthetic comparison and upstream review in RECOGNIZER_REVIEW.md; Android challenger and held-out real speech pending. |
| R2 | Partial | Typed phrase regression tests added; licensed held-out acoustic corpus and guided device evaluation pending. |
| R3 | Partial | Compact grammar and bounded typed actions added; recognizer comparison and measured size pending. |
| R4 | Pending | Existing active-media block retained until stronger wake and rejection evidence. |
| R5 | Partial | Timer queries, volume controls, media toggle and aliases added; explicit foreground activation can handle timer/brightness during playback. Device verification pending. |
| R6 | Pending | Expansion gated on core device evidence. |
| R7 | Partial | Pinned model input cache added. An x86_64 debug-only emulator smoke job and APK footprint reporting have been added for the next exact-source run. Run 50464979308 failed on a Kotlin context reference; repaired in a7a86ea, run 50465270796 passed in 169 s. Baseline 49528695381 took 154 s. Cache benefit requires a warm run. |
| R8 | Device pending | No connected OPPO; real speech, media, battery, mic handoff and lock tests outstanding. |
| R9 | Pending | Full bundle configured for candidate; RELEASE_READY remains 0. |
| R10 | Pending | Final release verification and handoff outstanding. |

## Recognition path

BackgroundWakeService retains PCM after a KWS hit, StreamingSpeech provides ASR, SemanticEndpointer requires stable final text, NativeCommandParser produces typed commands, and WakeBackgroundTask carries bounded arguments to WakeActionReceiver and WakeBackgroundExecutor. Manual activation uses AudioGate and one-shot confirmation. Current automatic dispatch blocks active media and is limited by opt-in settings. The new CorePhraseGrammar expands whole-utterance parsing; its text tests do not establish acoustic accuracy.

## Next work

Verify the exact candidate workflow, compare licensed recognizers on identical audio, complete device evaluation and resolve remaining gates before publishing. Never infer physical acceptance from CI.

## Verification checkpoint

The 19-test local Kotlin subset passed with Android-independent stubs, including all 20 core intent text mappings. Android CI success applies to a7a86ea and predates the latest explicit foreground media change. The foreground media change and guided non-executing 24-prompt evaluation passed Actions 50466257746. Further changes add a bounded foreground-only core action policy and production-parser benchmark scoring. These require a new exact-source run. No signed candidate was published.

The foreground core action policy has passed local Kotlin tests; the background active-media restriction remains in place. Emulator coverage is a smoke test of offline installation, same-build reinstall, restart and lock/unlock. It does not cover real microphones, ColorOS, a signed cross-version upgrade or battery.

## Candidate validation — 2026-12-19

- Source a3177d8f6d360908d17d36002667833f6805c918 passed [Actions 50467808134](https://github.com/Batmancpu/Assistant/actions/runs/50467808134). Validate and emulator succeeded; publish was skipped by the release gate.
- Full unsigned ARM64 candidate 100898661 bytes. CI verified package, permissions, native libraries, model payloads, notices and synthetic acoustic control. The separate x86_64 debug emulator passed offline clean install, same-build reinstall, restart and lock/unlock smoke checks. No cross-version signed upgrade was tested.
- The 20 core intents have a versioned paraphrase corpus with text regression tests. Foreground activation permits one-shot stable allowlisted core actions during media playback. Background wake dispatch remains gated. Synthetic recognizer comparisons show wrong-action risks and cannot establish owner speech accuracy.
- Physical OPPO testing remains unavailable here. Wake recall, false wakes/hour, real speech accuracy, media coexistence, microphone handoff, PSS, battery and latency remain unmeasured. R1 acoustic challenger integration, R2 real held-out corpus, R4 background calibration and R6 expansion remain incomplete.
- No signed v0.0.40 release was published. The existing public v0.0.39 is unchanged. For owner device testing before production, the directive requires explicit authorization for a separately identified signed evaluation release. Do not enable production publication on synthetic evidence.
