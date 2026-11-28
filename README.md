# Studio

An Android-only, local-first motion graphics and animation studio.

This repository is independent of `AnimeScienceStudio_Next`. It is intended for the Android application, its reusable Android-native rendering/editing components, and the production workflow that runs on supported Android devices.

## Product direction

Create an editable, professional motion-graphics studio that can help turn a topic or prompt into a complete video: research and fact-checking, scripting, storyboarding, asset discovery, procedural artwork, animation, compositing, narration, subtitles, sound design, and export.

The first production target is a science documentary, but the application itself must remain genre-independent.

## Visual production decision

**Studio does not depend on AI image or video generation.** Visual assets will be downloaded from legitimate online providers or imported by the user, then cached for offline reuse. Additional artwork—scientific diagrams, graphs, waveforms, typography, shapes, particles, backgrounds and transitions—will be created by Studio's own procedural animation engine.

No diffusion model is required or planned as a core dependency. The phone should spend its resources on editing, decoding only the assets in use, and rendering frames—not generating large images.

See:
- `docs/ASSET_PIPELINE.md` — provider strategy, provenance, downloads, caching and procedural graphics.
- `docs/LOCAL_AI_RUNTIME_PLAN.md` — optional local text/speech AI, with no image generation.
- `docs/ARCHITECTURE_DECISIONS.md` — product and device constraints.

## Device-first constraints

- Initial reference device: CMF Phone 1, 6 GB RAM, Android 16, Dimensity 7300 / Mali-G615.
- Design for bounded memory, thermal-aware workloads, resumable rendering, progressive previews, and sequential model loading.
- Target 720p editing previews and 1080p final output initially; benchmark before making performance guarantees.
- Prefer local/offline operation. Optional online services must not make essential workflows depend on paid API keys.
- Do not claim a feature is implemented until it is connected to the production path and verified.

## Reuse-first engineering

Prefer auditing, adapting, and integrating mature open-source Android projects and libraries over rebuilding equivalent systems. Keep third-party code modular, record provenance and licence obligations, and write new code only for missing integration or capabilities.

Candidate projects under evaluation:
- [KinetiFrame](https://github.com/DonnC/kinetiframe) — Android 2D animation, character rigs, project model, and export.
- [OpenCut](https://github.com/zaitxcode/opencut) — Android timeline, compositor, audio/video export.
- [MotionForge](https://github.com/Rustys90/motionforge) — Android motion-graphics rendering and keyframes.

No candidate is adopted as the foundation until its source, build configuration, licence, production code paths, and device suitability have been audited.

## First production

**Video 001 — Many-Worlds Interpretation (MWI)**

Explain superposition, the measurement problem, Everett's no-collapse proposal, decoherence, branching, and the interpretation's limits. Clearly distinguish the interpretation from experimentally established facts: branching worlds are not independently observed universes.

## Build and install using only your Android phone

You do not need Android Studio, a laptop, or Codex.

Every push to this branch triggers the GitHub Actions workflow at `.github/workflows/android.yml`. The workflow builds the debug APK in a GitHub-hosted runner and uploads it as an artifact.

1. Open the repository in GitHub while signed in.
2. Open **Actions** → **Android APK**.
3. Select the newest run for `codex/android-studio-bootstrap`.
4. Wait for the build and tests to finish successfully.
5. Under **Artifacts**, tap **Studio-debug-apk** to download the ZIP.
6. Open the ZIP on your phone and install `app-debug.apk`. Android may ask you to allow installs from your browser or file manager.

Artifacts are temporary and currently retained for 14 days. If a build fails, inspect its logs; do not install an artifact from a failed run.

## Current implementation status

The repository currently contains the initial Compose app, local project persistence, serializable procedural graphic elements, deterministic animation math and a Canvas renderer foundation, plus an asset provenance model/store for importing files into app-private storage. The asset provider search/download UI, timeline, integrated composition preview, audio/video export and local AI runtimes are still future work. The first cloud build must pass before any APK is considered verified.
