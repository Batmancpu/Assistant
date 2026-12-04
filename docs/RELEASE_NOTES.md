Friday v0.0.27 — acoustic recognition repair

The previous owner diagnostic showed 16 missed wake attempts and blank ASR despite nonzero microphone audio. The original 20M ASR missed all seven synthetic wake samples, while the existing KWS detected all seven. The older ASR decoded the publisher reference but clipped its beginning; changing decoder/joiner precision and leading silence did not correct short-phrase results. The pinned newer English Zipformer2 candidate recovered the complete reference and recognized a positive wake sample, brightness and calculation controls. It remains a device-testing release, not a claim of validated real-world wake accuracy.

- Use the standard Android MIC route used by the official Sherpa Android examples rather than VOICE_RECOGNITION on all capture paths.
- Replace only the ASR pack with the pinned English Zipformer2 June 2023 mixed precision model; original wake model, sensitivity, app identity, signer and offline operation are preserved. Automatic versioned provisioning keeps the prior model revision in private storage and existing settings/learning.
- Completed training utterances explicitly flush native streams; the independent KWS and ASR counters remain separate.
- Actual positive and negative acoustic CI checks use the exact bundled weights and pinned host runtime, plus a real reference sample. A selected synthetic fixture is decoded locally on Android before capture; its recognition state is discarded. The fixture cannot execute commands.
- Report includes aggregate RMS, DC offset, zeros, clipping, crossing counts and control-test results. No raw user speech or transcripts persisted or exported.

Update in place through Obtainium; both packs are bundled. Open Friday, let offline provisioning complete, and test the wake phrase again. Copy full diagnostics & logs if it fails. No physical Oppo acceptance, battery or memory performance claim.