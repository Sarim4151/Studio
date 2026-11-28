# Studio

An Android-only, local-first AI-assisted motion graphics and animation studio.

This repository is independent of `AnimeScienceStudio_Next`. It is intended for the Android application, its reusable Android-native rendering/editing components, and the production workflow that runs on supported Android devices.

## Product direction

Create an editable, professional motion-graphics studio that can help turn a topic or prompt into a complete video: research and fact-checking, scripting, storyboarding, asset discovery, original artwork, animation, compositing, narration, subtitles, sound design, and export.

The first production target is a science documentary, but the application itself must remain genre-independent.

## Device-first constraints

- Initial reference device: CMF Phone 1, 6 GB RAM, Android 16, Dimensity 7300 / Mali-G615.
- Design for bounded memory, thermal-aware workloads, resumable rendering, progressive previews, and sequential model loading.
- Target 720p editing previews and 1080p final output initially; benchmark before making performance guarantees.
- Prefer local/offline operation. Optional online services must not make essential workflows depend on paid API keys.
- Do not claim a feature is implemented until it is connected to the production path and verified.

## Reuse-first engineering

Prefer auditing, adapting, and integrating mature open-source Android projects, libraries, renderers, codecs, and models over rebuilding equivalent systems. Keep third-party code modular, record provenance and licence obligations, and write new code only for missing integration or capabilities.

Candidate projects under evaluation include:
- [KinetiFrame](https://github.com/DonnC/kinetiframe) — Android 2D animation, character rigs, project model, and export.
- [OpenCut](https://github.com/zaitxcode/opencut) — Android timeline, compositor, audio/video export.
- [MotionForge](https://github.com/Rustys90/motionforge) — Android motion-graphics rendering and keyframes.

No candidate is adopted as the foundation until its source, build configuration, licence, production code paths, and device suitability have been audited.

## First production

**Video 001 — Many-Worlds Interpretation (MWI)**

Explain superposition, the measurement problem, Everett's no-collapse proposal, decoherence, branching, and the interpretation's limits. Clearly distinguish the interpretation from experimentally established facts: branching worlds are not independently observed universes.

## Project documentation

- `docs/ARCHITECTURE_DECISIONS.md` — product constraints and integration strategy.
- `docs/VIDEO_001_MWI.md` — first video's scientific and production brief.

## Status

Repository initialized. The Android application implementation and build verification are not yet complete.


## Build and install using only your Android phone

You do not need Android Studio, a laptop, or Codex.

Every push to this branch triggers the GitHub Actions workflow at `.github/workflows/android.yml`. The workflow builds the debug APK in a GitHub-hosted runner and uploads it as an artifact.

1. Open the repository in GitHub while signed in.
2. Open **Actions** → **Android APK**.
3. Select the newest run for `codex/android-studio-bootstrap`.
4. Wait for the build and tests to finish successfully.
5. Under **Artifacts**, tap **Studio-debug-apk** to download the ZIP.
6. Open the ZIP on your phone and install `app-debug.apk`. Android may ask you to allow installs from your browser or file manager.

Artifacts are temporary and currently retained for 14 days. If a build fails, open the run and inspect its logs; do not install an artifact from a failed run.

The app is currently an early foundation with local project creation and persistence. It is not yet the complete animation/video studio.
