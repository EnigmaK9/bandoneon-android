# Bandoneón Argentino Doble A (Native Android · Kotlin)

Native Android (Kotlin) simulator of the **Argentine Doble A Bandoneon (142 tonos, Rheinische Tonlage)** built for low-latency multi-touch playing on tablets and phones, completely offline.

## Features
- **71 Bisonoric Buttons (33 Bass + 38 Cantabile)**: Overlap-free curved Doble A coordinates with dynamic 1:1 edge-to-edge scaling so buttons stay as large as possible on any screen size.
- **Two Ergonomic Layouts**:
  - **Tradicional**: Classic vertical Doble A orientation.
  - **Teclado (manos paradas)**: Symmetrical `±90°` rotated keyboard orientation (`D5` Pinky outward → `D2` Index next to bellows & `1 · AIRE`).
- **Ergonomic Finger Guides (`🖐️ Dedos`)**: Color-coded rings and `D2–D5` badges per button, plus live finger readout.
- **Native Low-Latency Audio (`AudioTrack`)**: Dedicated `THREAD_PRIORITY_URGENT_AUDIO` polyphonic engine playing real Aníbal Troilo Doble A multi-samples (`mi_troilo/*.wav`) with **Fila D'Arienzo 1940 (4x)** ensemble mode, **Troilo Solista**, bellows expression, air-valve breath, and stereo hall reverb.
- **26 Built-In Complete Scores & Practice Mode**: Offline sequencer with independent right/left articulation, legato ties (`tieRight`/`tieLeft`), swells, seamless `loopStartStep` looping, variable tempo (`60%–115%`), and step-by-step Practice Coach (`🎯`).
- **Immersive Fullscreen + Hide-Bar Mode (`▲` / `▼ Menú`)**: Uses 100% of the tablet screen for maximum finger comfort.

## Build & Install
```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
