# Friday

**Development checkpoint** — Reliability First changes are under validation. The latest candidate passed automated checks, but physical acceptance remains pending. See [reliability status](docs/reliability/STATUS.md). The public release below remains v0.0.39.

**Full installer refresh 0.0.39** · Install the latest signed release directly. Both models are included. Tap Run Friday system check, then copy or save the report. The older installer below remains the compatibility reference.

<img src="branding/friday/friday_readme.png" width="128" alt="Friday glass sphere" />

Friday by Mangaloads is an offline English Android voice assistant for Android 15 ARM64, with Oppo Reno 10 5G / ColorOS 15 as the reference device. No account, cloud inference or INTERNET permission. Package: `com.mangoloads.siri`.

## Install once, update normally

**Older recovery option:** [Download the full v0.0.35 installer (100.72 MB)](https://github.com/Batmancpu/Assistant/releases/download/v0.0.35/Friday-0.0.35-arm64.apk). Open Friday and complete offline model provisioning **before** updating. Both speech and Hey Friday models are installed into private storage.

**Existing installations with both models ready:** add `https://github.com/Batmancpu/Assistant` to Obtainium, or [download the latest signed APK](https://github.com/Batmancpu/Assistant/releases/latest). After the one-time v0.0.35 full installer, routine thin releases omit unchanged model weights (v0.0.39 is a full installer by request) (v0.0.38 verified APK: 36.75 MB, about 64% smaller than the full installer). Install over the existing app; do not uninstall or clear storage. Same package and signing certificate. The APK is still a complete application binary, not a binary delta.

### Offline recovery / installed the latest APK first?

Download the two matching recovery ZIPs (do not extract them): [speech model](https://github.com/Batmancpu/Assistant/releases/download/v0.0.30/Friday-ASR-zipformer2-en-v2.zip) and [wake model](https://github.com/Batmancpu/Assistant/releases/download/v0.0.30/Friday-KWS-gigaspeech-en-v1.zip). In Friday, select the requested ZIP through the Android file picker, then select the other when prompted. Model files and metadata are verified before installation. If already on a newer version, do not downgrade or uninstall to recover models.

Full installer and recovery assets remain pinned for this model revision. A future incompatible model change requires a new full installer and updated recovery links. The old `com.mangoloads.assistant` benchmark is a different app.

## Current status

Friday stops microphone capture and model inference when the display is off or the device is locked. If enabled, it requests wake listening again on unlock; hard OFF remains persistent. Android may retain the OS-bound assistant component and deliver already scheduled timer/reminder alerts. Recognition and device commands still require physical validation. See the [audit repair status](docs/AUDIT_20261206_REPAIR_STATUS.md). See [device acceptance](docs/DEVICE_ACCEPTANCE.md), [engineering](docs/ENGINEERING.md), [model provenance](docs/MODELS.md), [open-source implementation audit](docs/OPEN_SOURCE_IMPLEMENTATION_AUDIT.md) and [canonical visual identity](docs/FRIDAY_VISUAL_IDENTITY.md).
