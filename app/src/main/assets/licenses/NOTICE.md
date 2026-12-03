# Third-party software and model notices (B1 audit)

Assistant packages the pinned sherpa-onnx Android AAR v2.0.3 and the English streaming Zipformer 20M INT8 model, not Moonshine or any KWS model. Original licenses and notices collected from the source revisions are included alongside this file. Final binary provenance and transitive notice audit remain pending.

ONNX Runtime 1.28.2 MIT license and ThirdPartyNotices are recovered from Intel's public fork at source revision 33ca9628233dc8f002435e868d4c2e9f82766ca1; VERSION_NUMBER is 1.28.2. Microsoft tag lookup was unavailable. Verify the actual Android build source and extracted AAR library against pinned ORT archive before publication.

Model: https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-20M-2023-02-17/tree/d42f2d9f7ca24806fb667456a18a9f1b60f70d16 (Apache-2.0, license text included as sherpa-onnx-LICENSE). Based on https://huggingface.co/desh2608/icefall-asr-librispeech-pruned-transducer-stateless7-streaming-small (Apache-2.0), converted and quantized by the upstream model publisher. LibriSpeech ASR corpus, Vassil Panayotov, Guoguo Chen, Daniel Povey and Sanjeev Khudanpur, https://www.openslr.org/12/ , CC BY 4.0 https://creativecommons.org/licenses/by/4.0/. Original corpus audio is not packaged. Exact model binary hashes: scripts/fetch-models.sh.

Source license manifest:
- sherpa-onnx: https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.3/LICENSE
- onnxruntime: https://github.com/intel/onnxruntime/blob/33ca9628233dc8f002435e868d4c2e9f82766ca1/LICENSE
- onnxruntime: https://github.com/intel/onnxruntime/blob/33ca9628233dc8f002435e868d4c2e9f82766ca1/ThirdPartyNotices.txt
- kaldi-native-fbank: https://github.com/csukuangfj/kaldi-native-fbank/blob/v1.23.1/LICENSE
- kaldi-native-io: https://github.com/csukuangfj/kaldi_native_io/blob/v1.23.2/LICENSE
- kissfft: https://github.com/mborgerding/kissfft/blob/febd4caeed32e33ad8b2e0bb5ea77542c40f18ec/COPYING
- kissfft: https://github.com/mborgerding/kissfft/blob/febd4caeed32e33ad8b2e0bb5ea77542c40f18ec/LICENSES/BSD-3-Clause
- openfst: https://github.com/csukuangfj/openfst/blob/v1.8.5-2026-07-09/AUTHORS
- openfst: https://github.com/csukuangfj/openfst/blob/v1.8.5-2026-07-09/COPYING
- utf8proc: https://github.com/JuliaStrings/utf8proc/blob/v2.12.0/LICENSE.md
- kaldifst: https://github.com/k2-fsa/kaldifst/blob/v1.9.0/LICENSE
- kaldi-decoder: https://github.com/k2-fsa/kaldi-decoder/blob/v0.4.0/LICENSE
- kaldi-hmm-gmm: https://github.com/csukuangfj/kaldi-hmm-gmm/blob/v1.2.1/LICENSE
- simple-sentencepiece: https://github.com/pkufool/simple-sentencepiece/blob/v0.7/LICENSE
- json: https://github.com/nlohmann/json/blob/v3.12.0/LICENSE.MIT
- hclust-cpp: https://github.com/csukuangfj/hclust-cpp/blob/2026-02-25/LICENSE
