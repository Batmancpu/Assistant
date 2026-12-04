Friday v0.0.23 — guided setup and real wake-training flow.

- Replace the benchmark-style button wall with a progressive nine-step setup, a visible progress indicator and grouped everyday, voice, permissions and advanced controls.
- Check installed offline models and actual Android permissions before advancing. Explain optional assistant, notification, exact alarm, device-setting and media access individually. Preserve setup position across settings navigation and biometric re-entry.
- Resume the requested operation after permission grant; reject denied, stale and unknown continuations. Offer Android app settings when the permission prompt is no longer available.
- Start real microphone-backed Hey Friday calibration from the training step. Show each of 20 practice and 10 held-out validation recordings, explicit recording status, retry and stop. Apply sensitivity changes only when existing validation criteria justify them. This is local threshold calibration, not voice-model retraining.
- Keep background wake as an explicit preview trial; no new overlay, accessibility, network or other permissions. No change to command authority, hard OFF, canonical assets, signer, compatible personal data, ASR/KWS weights or runtime. Full offline bootstrap remains enabled.

Install only the signed APK. Existing compatible models are preserved. Automated test/build/release verification does not replace physical ColorOS permission, microphone, calibration or background-wake validation.
