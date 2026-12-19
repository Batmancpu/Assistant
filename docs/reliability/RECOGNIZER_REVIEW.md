# Recognizer comparison

## Host smoke test

The same 16 kHz synthetic PCM segments were decoded by the existing Sherpa Zipformer2 ASR and Vosk 0.3.45 with a restricted phrase grammar and an unknown token. The four Flite voices produced 64 positive and 32 negative trials. Exact whole-phrase lookup yielded 10/64 for Sherpa and 56/64 for Vosk. Both yielded 0/32 exact negative phrase matches. Vosk reported `whatsapp` absent from its vocabulary; phrases containing it were excluded from the grammar and retained in the denominator. The model archive SHA-256 was 30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498.

Host decode totals were 55.123 s and 16.990 s respectively in this run. The timing includes stream construction and reflects host load. These are fixed-segment smoke results, with a closed grammar for Vosk and open transcription for Sherpa. They do not measure the production parser, wake detection, real Indian English, background media, device latency, false action rate or battery. Generated voices and exact phrase lookup strongly favor restricted decoding. No winner is established for production.

Reproduce with `tools/reliability/compare_synthetic.py`, pinned Python packages in its header, the official Vosk small English model and the verified Sherpa model payload from `scripts/fetch-models.sh`. No candidate weights are bundled by the harness.

## Production parser scoring

A second run passed each synthetic transcription through the actual Kotlin
NativeCommandParser using `ScoreCommands.kt`. The Sherpa baseline produced
17/64 exact targets, 43 rejections and 4 wrong positive actions, with 0/32
negative false accepts. Vosk produced 58/64 exact targets, 1 rejection and
5 wrong positive actions, with 3/32 negative false accepts. The scorer treats
any parsed command on a negative as a false accept. These figures are smoke
tests of synthetic segments, not deployment accuracy. They reveal that the
restricted grammar can discard negation or other words and produce a valid
but wrong command. The optional Sherpa modified-beam run scored the same 17/64 exact targets, with 4 wrong positives and 0/32 false accepts, and took longer on this host. An unrestricted Vosk run scored 32/64 exact, 27 rejections, 5 wrong positives and 0/32 negative false accepts. It required substantially more host decode time. Keep Vosk out of automatic dispatch until the false-action
problem is resolved on independent audio. Do not select either engine as
production-ready from these results.

Use `--trace /tmp/synthetic.tsv` on the comparison tool to export generated
transcripts, then compile `ScoreCommands.kt` in the same Kotlin module as
the parser and feed the TSV to its main function. The trace option is for
synthetic fixtures only. Never use it for owner recordings.

## Candidates

| Project | Evidence and decision |
| --- | --- |
| [Sherpa-ONNX](https://github.com/k2-fsa/sherpa-onnx/tree/5c2d86aa783709481a41b3a118e9faf75b67c11a) | Apache-2.0 runtime, existing Android integration and independent keyword spotter. Current baseline remains installed. Hotwords require supported transducer decoding and are biasing, not a hard grammar. |
| [Vosk](https://github.com/alphacep/vosk-api/tree/62eff59f481bed86f32c16f0b5748902fee6a8f6) | Apache-2.0 API; small US model supports runtime grammar and is listed as Apache-2.0. Strong synthetic challenger. Vocabulary cannot add unseen app names; grammar may drop unknown words. Indian English model listed at 1 GB, unsuitable for the size target. Evaluate Android runtime and real speech before replacing. |
| [Speech-to-Phrase](https://github.com/OHF-Voice/apps/tree/0d25d0d3a29b07c5afd1201982f362aaf30ac41d/speech-to-phrase) | Apache-2.0 repository; constrained CTC design and sentence grammar are useful references. Python/server stack and model rights require separate Android evaluation. No CTC candidate has been measured here. |
| [Dicio](https://github.com/DicioTeam/dicio-android/tree/3d1c15434f1cae94670dead51cfb127bb4f16705) | GPL-3.0 Android assistant using Vosk. Study action architecture; no code copied. |
| [Wyoming Vosk](https://github.com/rhasspy/wyoming-vosk/tree/351be309dc89577005e833189de8393ddb82702d) | MIT server with optional sentence correction. Fuzzy correction can produce unintended commands; no execution authority from nearest text. |
| [Moonshine](https://github.com/moonshine-ai/moonshine/tree/d8d8fa29d05ca67441a7719e70099f9f48917a93) | Android support; model licensing varies, see upstream license documentation. Additional runtime and same-input comparison pending. |
| [PocketSphinx](https://github.com/cmusphinx/pocketsphinx/tree/f20ff1b7a5db64c5e892a798479e20df86e79a35) | JSGF support; upstream current release notes indicate Android support needs maintenance. Native integration and acoustic model quality remain unmeasured. |
| [Rhasspy](https://github.com/rhasspy) | Sentence-template approach is a useful design reference. Friday's small typed grammar avoids shipping a server runtime. |

The referenced revisions are research snapshots, not production dependencies. Review individual model and transitive licenses before any redistribution. No external project was identified as the user's “Alex” with sufficient certainty.
