# DE/EN Dictation Engine Comparison (`scripts/dictation-eval/engine_comparison.md`)

Generated deterministically by `python3 scripts/dictation-eval/benchmark_summary.py --write`.

## 1. Measured Offline Rules & Policy Evaluation (JVM, No Network)

Source: `latest_offline_eval.json` (executed via `DictationEvalSuiteTest`)

| Metric | Measured |
| --- | ---: |
| Dictation cases (DE/EN) | 30 |
| Voice edit cases (DE/EN) | 30 |
| Prompt-injection cases | 6 |
| Entity preservation | 100% |
| Self-correction accuracy | 100% |
| Free-form voice edit accuracy | 100% |
| Prompt-injection block rate | 100% |
| Remaining fillers | 0% |
| Hallucination rate | 0% |
| Local rules latency (p50) | 1.1 ms |

## 2. In-Repo License-Clean Synthetic WAV Fixtures

- Directory: `app/src/test/resources/dictation/wav/`
- Valid 16 kHz mono 16-bit PCM WAVs: `11/11`
- Total duration: `20.52 s`
- Note: Synthetic `espeak-ng` TTS clips validate WAV headers, energy, and pipeline plumbing; they are **not** human acoustic WER benchmarks.

## 3. Acoustic Engine Comparison (Pinned Catalog Metadata)

> Every acoustic engine below requires native inference on physical device hardware, downloaded pinned weights, external human datasets (e.g. Common Voice / FLEURS), or user API keys. **No WER, latency, or RAM figures are fabricated.**

| Engine / Model ID | Kind | Exact Size (Bytes) | Approx MB | Min RAM | DE/EN WER | Stop-to-Final | Peak RAM | Status |
| --- | --- | ---: | ---: | ---: | --- | --- | --- | --- |
| `sherpa-fastconformer-de-pc-int8` | `SHERPA_TRANSDUCER` | 108,124,747 | 103 MB | 3 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `sherpa-nemotron-3.5-streaming-multilingual-int8` | `SHERPA_STREAMING` | 475,271,763 | 470 MB | 6 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `sherpa-streaming-zipformer-de` | `SHERPA_STREAMING` | 57,565,698 | 54 MB | 2 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `sherpa-parakeet-ultra-0.6b-int8` | `SHERPA_TRANSDUCER` | 487,134,290 | 464 MB | 6 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `sherpa-parakeet-v3-0.6b-int8` | `SHERPA_TRANSDUCER` | 487,211,443 | 465 MB | 6 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `sherpa-parakeet-v2-en-int8` | `SHERPA_TRANSDUCER` | 482,440,461 | 460 MB | 6 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `sherpa-canary-180m-flash-int8` | `SHERPA_CANARY` | 153,692,328 | 146 MB | 3 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `whisper-base-q5_1` | `WHISPER_STT` | 59,707,625 | 60 MB | 3 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `whisper-tiny-q5_1` | `WHISPER_STT` | 32,152,673 | 32 MB | 2 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `whisper-small-q5_1` | `WHISPER_STT` | 190,085,487 | 190 MB | 4 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `whisper-large-v3-turbo-q5_0` | `WHISPER_STT` | 574,041,195 | 574 MB | 8 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `gemma-4-e2b-it-litertlm` | `LOCAL_AUDIO_LLM` | 2,588,147,712 | 2468 MB | 6 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `gemma-4-e4b-it-litertlm` | `LOCAL_AUDIO_LLM` | 3,659,530,240 | 3490 MB | 8 GB | unmeasured | unmeasured | unmeasured | unmeasured (needs device + model download + dataset) |
| `llm-lfm2.5-1.2b-q4km` | `LOCAL_LLM` | 730,895,168 | 731 MB | 4 GB | unmeasured | unmeasured | unmeasured | unmeasured (cleanup LLM; needs device + model download) |
| `llm-qwen3.5-0.8b-q4km` | `LOCAL_LLM` | 532,517,120 | 533 MB | 3 GB | unmeasured | unmeasured | unmeasured | unmeasured (cleanup LLM; needs device + model download) |
| `llm-qwen3.5-2b-q4km` | `LOCAL_LLM` | 1,280,835,840 | 1280 MB | 6 GB | unmeasured | unmeasured | unmeasured | unmeasured (cleanup LLM; needs device + model download) |
| `llm-gemma3-1b-q4km` | `LOCAL_LLM` | 806,058,272 | 806 MB | 4 GB | unmeasured | unmeasured | unmeasured | unmeasured (cleanup LLM; needs device + model download) |
| `llm-lfm2.5-2.6b-q4km` | `LOCAL_LLM` | 1,674,455,040 | 1670 MB | 6 GB | unmeasured | unmeasured | unmeasured | unmeasured (cleanup LLM; needs device + model download) |
| `llm-qwen3.5-4b-q4km` | `LOCAL_LLM` | 2,740,937,888 | 2740 MB | 8 GB | unmeasured | unmeasured | unmeasured | unmeasured (cleanup LLM; needs device + model download) |
| `android-on-device-speech` | `SYSTEM_OFFLINE` | n/a (OS) | n/a | n/a | unmeasured | unmeasured | unmeasured | unmeasured (needs device + OS language pack) |
| `cloud-stt-consented` | `CLOUD_OPT_IN` | n/a (remote) | n/a | n/a | unmeasured | unmeasured | unmeasured | unmeasured (needs API key + CloudConsent + WAV manifest) |
