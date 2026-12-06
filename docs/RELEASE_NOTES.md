Friday v0.0.35 — refreshed full offline installer

- One-time owner-requested full APK with both production speech-recognition and Hey Friday wake-word model packs included, their vocabularies, metadata and licenses, and the pinned ARM64 Sherpa-ONNX runtime.
- Includes all existing v0.0.30–34 repairs: offline recovery, manual/background microphone handover, command endpoint and wake-to-command recovery, validated personal command confirmation and optional timer/brightness execution, generic audio contention recovery, and explicit cooperative brrBoard microphone coordination.
- No new model revision, no model download, no new permission, no signing change, no reset of compatible installed models or personal profiles.
- Existing installations update in place; new installations provision both bundled models directly. Subsequent compatible routine releases return to thin APKs. The existing v0.0.30 recovery ZIPs remain compatible.

This is a refreshed full installer, not a claim of new recognition or task-execution fixes beyond v0.0.34. Physical ColorOS testing and broader automatic command execution remain outstanding.