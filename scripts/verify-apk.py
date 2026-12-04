#!/usr/bin/env python3
import sys, zipfile, hashlib, io, os
expected_model={
    "encoder.onnx":"563fde436d16cf7607cf408cd6b30909819d03162652ef389c2450ced3f45ac1",
    "decoder.onnx":"7bf787f90b194b307e5a4ad6a34fadb4e748304c35f78a8d66358a05b13ee6ef",
    "joiner.onnx":"d944208d660d67c8d72cd2acaeac971fa5ceb8c80e76c1968148846fedd6e297",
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
    assert metadata["revision"] == "zipformer2-en-672fbf1-v2" and metadata["modelType"] == "zipformer2"
    control = z.read("assets/acoustic-control.pcm")
    assert 0 < len(control) <= 160000 and len(control) % 640 == 0
    print("Embedded acoustic control SHA256", hashlib.sha256(control).hexdigest())
    for name, digest in expected_model.items():
        assert metadata[name] == digest, name
    for name in notices:
        assert len(z.read("assets/licenses/"+name))>0, name
    assert "https://github.com/Batmancpu/Assistant/releases/tag/v0.0.1" in z.read("assets/licenses/NOTICE.md").decode()
    packaged = {name for name in names if name.startswith("assets/bootstrap/") and not name.endswith("/")}
    bootstrap = os.environ.get("BOOTSTRAP_MODELS", "0")
    assert bootstrap in {"0", "1"}, bootstrap
    expected_packs = {
        "asr": (None, "model.properties") # outer digest pinned after held candidate build,
        "kws": ("e72f544f332cea68961293a2bd161c77098ae51d4a1703c630ab95736b537bf5", "kws.properties"),
    }
    assert packaged == ({f"assets/bootstrap/{kind}.zip" for kind in expected_packs} if bootstrap == "1" else set())
    if bootstrap == "1":
        for kind, (digest, descriptor) in expected_packs.items():
            payload = z.read(f"assets/bootstrap/{kind}.zip")
            if digest is not None: assert hashlib.sha256(payload).hexdigest() == digest, kind
            else:
                assert os.environ.get("RELEASE_READY") == "0", "Unpinned model pack cannot publish"
                print("Held candidate ASR pack SHA256", hashlib.sha256(payload).hexdigest())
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
