#!/usr/bin/env python3
import sys, zipfile, hashlib, io, os
expected_model={
    "encoder.onnx":"3810755ce7c3ab26b42a8bcf39d191308fa27fb0f53358823ba46141d03b7eb3",
    "decoder.onnx":"21e2a2acd961b3ac72f55be2f10f1a285e1b0b0ba010d7c0b6eab141411b163c",
    "joiner.onnx":"e085d73b593cf9b0707f370dbd656d58327d3fe36d80d849202ef81df02cb01e",
    "tokens.txt":"49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb",
}
notices={"NOTICE.md","sherpa-onnx-LICENSE","onnxruntime-LICENSE","onnxruntime-ThirdPartyNotices.txt",
"kaldi-native-fbank-LICENSE","kaldi-native-io-LICENSE","kissfft-COPYING","kissfft-LICENSES-BSD-3-Clause",
"openfst-AUTHORS","openfst-COPYING","utf8proc-LICENSE.md","kaldifst-LICENSE","kaldi-decoder-LICENSE",
"kaldi-hmm-gmm-LICENSE","simple-sentencepiece-LICENSE","json-LICENSE.MIT","hclust-cpp-LICENSE",
"eigen-COPYING.APACHE","eigen-COPYING.BSD","eigen-COPYING.MINPACK","eigen-COPYING.MPL2","eigen-COPYING.README","eigen-LICENSE",
"android-ndk-30-NOTICE"}
with zipfile.ZipFile(sys.argv[1]) as z:
    names=z.namelist()
    libs=[n for n in names if n.startswith("lib/") and n.endswith(".so")]
    assert libs and all(n.startswith("lib/arm64-v8a/") for n in libs), libs
    assert "lib/arm64-v8a/libsherpa-onnx-jni.so" in libs
    assert hashlib.sha256(z.read("lib/arm64-v8a/libonnxruntime.so")).hexdigest()=="33847ad43bffe204699fd4a27f7f3603452a8cdaf2f9a44983a0bc31ffcf2da1"
    assert not any(n.startswith("assets/asr/") or n.endswith(".onnx") for n in names), "Unexpected model weights"
    metadata = dict(line.split("=", 1) for line in z.read("assets/model.properties").decode().splitlines())
    for name, digest in expected_model.items():
        assert metadata[name] == digest, name
    for name in notices:
        assert len(z.read("assets/licenses/"+name))>0, name
    assert "https://github.com/Batmancpu/Assistant/releases/tag/v0.0.1" in z.read("assets/licenses/NOTICE.md").decode()
    packaged = {name for name in names if name.startswith("assets/bootstrap/") and not name.endswith("/")}
    bootstrap = os.environ.get("BOOTSTRAP_MODELS", "0")
    assert bootstrap in {"0", "1"}, bootstrap
    expected_packs = {
        "asr": ("08aee01cb718290dabacab6c3bc9de02c31d6538bc5b7462f870bfd760bc8e00", "model.properties"),
        "kws": ("e72f544f332cea68961293a2bd161c77098ae51d4a1703c630ab95736b537bf5", "kws.properties"),
    }
    assert packaged == ({f"assets/bootstrap/{kind}.zip" for kind in expected_packs} if bootstrap == "1" else set())
    if bootstrap == "1":
        for kind, (digest, descriptor) in expected_packs.items():
            payload = z.read(f"assets/bootstrap/{kind}.zip")
            assert hashlib.sha256(payload).hexdigest() == digest, kind
            with zipfile.ZipFile(io.BytesIO(payload)) as pack:
                assert pack.testzip() is None
                metadata_bytes = z.read(f"assets/{descriptor}")
                assert pack.read("model.properties") == metadata_bytes, kind
                details = dict(line.split("=", 1) for line in metadata_bytes.decode().splitlines())
                names = {"encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt"}
                assert details["sampleRate"] == "16000" and details["featureDimension"] == "80"
                assert details["runtime"] == "sherpa-onnx-2.0.3" and details["abi"] == "arm64-v8a"
                assert details["schema"] == "1"
                if kind == "kws":
                    names.add("UPSTREAM-README.md")
                    assert details["phrase"] == "Hey Friday"
                    assert pack.read("keywords.txt") == z.read("assets/kws-keywords.txt")
                    assert pack.read("LICENSE") == z.read("assets/licenses/sherpa-onnx-LICENSE")
                    assert set(pack.namelist()) == names | {"model.properties", "keywords.txt", "LICENSE"}
                else:
                    assert pack.read("NOTICE.md") == z.read("assets/licenses/NOTICE.md")
                    assert pack.read("sherpa-onnx-LICENSE") == z.read("assets/licenses/sherpa-onnx-LICENSE")
                    assert set(pack.namelist()) == names | {"model.properties", "NOTICE.md", "sherpa-onnx-LICENSE"}
                assert len(pack.namelist()) == len(set(pack.namelist()))
                assert all(entry.compress_type == zipfile.ZIP_STORED for entry in pack.infolist())
                for name in sorted(names):
                    assert hashlib.sha256(pack.read(name)).hexdigest() == details[name], (kind, name)
                print(f"Verified embedded {kind} model files, manifest and licenses")
    print("Verified ARM64, pinned model declarations, bundled model policy and notices:", len(notices))
