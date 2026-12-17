# Parlo — Offline Face-to-Face Android Translator

Parlo is a 100% offline Android face-to-face translator built with **Kotlin, Jetpack Compose, and Material Design 3** (`minSdk 26`, portrait-locked). The `INTERNET` permission is used **strictly** for on-demand downloading of open-source offline language packs; all speech recognition (STT), neural machine translation, and speech synthesis (TTS) run entirely on-device.

## Key Features

- **Duo Mode Split-Screen (`Talk` Tab)**:
  - Top **180°-rotated Local pane** (no language selector) and bottom **upright User pane** (owns the language-pair selector, auto-speak toggle, and non-native English accent-boost toggle), starting at a **3/4 User · 1/4 Local** split.
  - **Fixed User-Side Dual-Button Dock**: Both User and Local speak buttons stay anchored outside the animated split-screen weight container so button coordinates never shift during 3/4 ↔ 1/4 transitions.
  - **Single Deterministic Gesture Handler (`awaitEachGesture`)**:
    - **Hold-to-talk**: Press starts recording immediately; release after ≥ 250 ms stops immediately and runs final translation.
    - **Tap-to-toggle**: Quick tap (< 250 ms) locks hands-free recording ON; a single subsequent tap stops and translates.
    - **Instant preemption & timeout recovery**: Pressing either button cancels active TTS, prior audio capture, or pending inference immediately; inference timeouts recover cleanly with inline errors.
  - **Multi-turn scrollable history** preserving previous and new turns with per-message offline TTS replay.
- **Quick-Use Phrasebook (`Preset` Tab)**:
  - Built-in everyday phrases across **Greetings, Directions, Food, Shopping, and Emergency** in all 6 languages, plus locally persisted **Add / Edit / Delete** custom phrases (Room).
  - Tap any phrase to show its target-language translation with a **Flip 180°** display toggle and offline TTS playback.
- **On-Demand Downloadable Language Manager (6 Languages)**:
  - **Chinese (`ZH`), English (`EN`), German (`DE`), Japanese (`JA`), Thai (`TH`), and Malay (`MS`)**.
  - Per-component tracking (STT, Translation, TTS), storage size readouts, archive integrity verification, cancel/retry, and reference-counted deletion of shared models.

## Verified Offline Model Stack

| Language | Offline STT (Sherpa-ONNX int8 + Silero VAD) | Offline Bidirectional Translation (ONNX Runtime) | Offline TTS (Sherpa-ONNX + `AudioTrack`) |
|---|---|---|---|
| **English (`en`)** | SenseVoice-small int8 + Silero VAD + PCM gain normalization + NS/AGC/AEC | NLLB-200-distilled-600M quantized (`eng_Latn`) | Piper VITS Amy int8 |
| **Chinese (`zh`)** | SenseVoice-small int8 + Silero VAD | NLLB-200-distilled-600M quantized (`zho_Hans`) | Piper VITS Xiao Ya int8 |
| **German (`de`)** | Whisper Base multilingual int8 + Silero VAD | NLLB-200-distilled-600M quantized (`deu_Latn`) | Piper VITS Thorsten int8 |
| **Japanese (`ja`)** | SenseVoice-small int8 + Silero VAD | NLLB-200-distilled-600M quantized (`jpn_Jpan`) | Supertonic-3 int8 (`ja`) |
| **Thai (`th`)** | Whisper Base multilingual int8 + Silero VAD | NLLB-200-distilled-600M quantized (`tha_Thai`) | MMS VITS Thai |
| **Malay (`ms`)** | Whisper Base multilingual int8 + Silero VAD | NLLB-200-distilled-600M quantized (`zsm_Latn`) | Piper VITS Bahasa int8 |

## Building & Testing

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Assemble installable debug APK (app/build/outputs/apk/debug/Parlo-debug-v1.0.0.apk)
./gradlew assembleDebug
```
