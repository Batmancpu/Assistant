# Model selection and provenance
Baseline: sherpa-onnx v2.0.3 Android AAR, SHA256 4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50, upstream https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.3 .
English streaming Zipformer 20M, upstream fixed revision d42f2d9f7ca24806fb667456a18a9f1b60f70d16:
https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-20M-2023-02-17
Hashes cross-checked against mirror provenance https://huggingface.co/ipsilondev/sherpa-onnx-streaming-zipformer-en-20M ; upstream model Apache-2.0 declared, full notices and source model/dataset obligations must be confirmed before public APK distribution. No claims of best accuracy. CPU-only INT8 encoder, decoder, joiner. Benchmark vs MIT English Moonshine v2 Small (123M), tiny if useful: https://github.com/moonshine-ai/moonshine .
Wake KWS candidate sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01, not packaged yet; https://k2-fsa.github.io/sherpa/onnx/kws/index.html . Benchmark dedicated trained wake classifier only after choosing phrase. Do not embed a noncommercial model or use paid/closed engine without owner agreement.
