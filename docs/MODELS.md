# Model selection and provenance
Baseline: sherpa-onnx v2.0.3 Android AAR, SHA256 4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50, upstream https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.3 .
English streaming Zipformer 20M, upstream fixed revision d42f2d9f7ca24806fb667456a18a9f1b60f70d16:
https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-20M-2023-02-17
Hashes cross-checked against mirror provenance https://huggingface.co/ipsilondev/sherpa-onnx-streaming-zipformer-en-20M ; upstream model Apache-2.0 declared, full notices and source model/dataset obligations must be confirmed before public APK distribution. No claims of best accuracy. CPU-only INT8 encoder, decoder, joiner. Benchmark vs MIT English Moonshine v2 Small (123M), tiny if useful: https://github.com/moonshine-ai/moonshine .
Wake KWS candidate sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01, not packaged yet; https://k2-fsa.github.io/sherpa/onnx/kws/index.html . Benchmark dedicated trained wake classifier only after choosing phrase. Do not embed a noncommercial model or use paid/closed engine without owner agreement.

## 2026-12-03 candidate audit
- Existing model SHA-256: encoder 3810755ce7c3ab26b42a8bcf39d191308fa27fb0f53358823ba46141d03b7eb3; decoder 21e2a2acd961b3ac72f55be2f10f1a285e1b0b0ba010d7c0b6eab141411b163c; joiner e085d73b593cf9b0707f370dbd656d58327d3fe36d80d849202ef81df02cb01e; tokens 49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb. Unchanged fetch script and runtime. Baseline CI verified fetch, not physical performance.
- Moonshine streaming English models MIT per https://github.com/moonshine-ai/moonshine/blob/main/docs/license.md ; 123M Small Streaming reported at https://github.com/moonshine-ai/moonshine/blob/main/docs/models/available-models.md . Keep as challenger, not packaged; Android supported upstream. Tiny secondary if viable. No candidate run on identical inputs yet.
- Sherpa open-vocabulary KWS GigaSpeech 3.3M documented at https://k2-fsa.github.io/sherpa/onnx/kws/index.html . License issue https://github.com/k2-fsa/sherpa-onnx/issues/4235 redirects to https://github.com/k2-fsa/sherpa-onnx/issues/3802 ; thread reports archive README Apache-2.0 and contributor update to ModelScope licensing, but verify actual archive and training data obligations before distribution. Not packaged. No hash claimed without artifact inspection.
- openWakeWord default pretrained models CC BY-NC-SA 4.0, rejected under current contract: https://github.com/dscripka/openWakeWord/blob/main/README.md . Independently permissive custom classifier may be evaluated only after provenance, accuracy, and Android overhead verification.
- No production model selection or comparative benchmark result. The baseline remains provisional; no duplicate runtime added.

- Moonshine Tiny Streaming is 34M parameters (distinct from legacy 27M Tiny); Small Streaming 123M. Publisher WER is not command accuracy or a device benchmark. Both remain untested challengers.

- ORT 1.28.2 MIT license and full ThirdPartyNotices recovered from Intel fork at 33ca9628233dc8f002435e868d4c2e9f82766ca1 (VERSION_NUMBER 1.28.2). Original source notice set and model attribution added to app assets. Exact binary provenance CI pending.

- B1 release uses unchanged pinned model/runtime; upstream Android build and exact ORT binary verified. Eigen source and NDK notices are included by release preparation; final release workflow evidence pending.

## B3 offline distribution
The B3 release moves the unchanged Zipformer payload into `Friday-ASR-zipformer-en-20m-v1.zip`. Exact model revision, runtime, ABI, sample rate, feature dimensions and per-file SHA-256 are declared by the app's pinned model.properties. Import requires exactly the expected stored ZIP entries, strict size and hash checks, original notices and native smoke-decode before installing the versioned set under app-private no-backup storage. The release records the digest of the archive. The old B2 APK's bundled assets cannot be recovered after it has been replaced; fresh installs and upgrades from B2 use the same explicit local import. No owner recordings or new weights are part of B3.
