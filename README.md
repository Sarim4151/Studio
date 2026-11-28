# Studio

An Android-only, local-first motion graphics and animation studio.

This repository is independent of `AnimeScienceStudio_Next`. It is intended for the Android application, its reusable Android-native rendering/editing components, and the production workflow that runs on supported Android devices.

## Product direction

Create an editable, professional motion-graphics studio that can help turn a topic or prompt into a complete video: research and fact-checking, scripting, storyboarding, asset discovery, procedural artwork, animation, compositing, narration, subtitles, sound design, and export.

The first production target is a science documentary, but the application itself must remain genre-independent.

## Visual production decision

**Studio does not depend on AI image or video generation.** Visual assets are found through a modular catalogue of free online providers or imported by the user, then cached for offline reuse. The current all-source search covers Wikimedia Commons, Openverse, NASA, Library of Congress, Art Institute of Chicago, The Met, Cleveland Museum of Art and Poly Haven. More public-domain, CC0, texture, 3D, font and sound libraries can be added through provider adapters. Android's system DownloadManager handles queued downloads. Additional artwork—scientific diagrams, graphs, waveforms, typography, shapes, particles, backgrounds and transitions—is created by Studio's procedural animation engine.

No diffusion model is required or planned as a core dependency. The phone should spend its resources on editing, decoding only the assets in use, and rendering frames—not generating large images.

The editor also includes an automatic motion-graphics project generator: enter a topic, optional key points, duration, a format (Explainer, Social Promo, Infographic or Kinetic Type) and a visual palette to build an editable multi-scene sequence with animated typography, procedural diagrams, data-driven bar charts, fade-through-black transitions, ambient particles and camera motion. It can optionally discover and import explicitly CC0 images, preserve their provenance, composite them as animated scene layers, and edit their position/size/opacity. It can also launch MP4 export automatically, routing projects longer than five minutes through resumable segmented rendering. This is a template-driven visual generator; it does not invent factual research or generate narration. See `docs/AUTO_MOTION_GENERATOR.md`.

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

The editor now has a basic procedural Canvas preview with add-circle/add-text controls and frame scrubbing, a serializable multi-track timeline/keyframe model with a vector-track creation control, a disk-backed asset catalogue with checksum deduplication and provenance, local file import, all-source online search adapters for seven free catalogues, and a system-managed HTTPS download queue with completion-import recovery. This is an early functional foundation, not a professional editor yet: keyframe editing, full media tracks, rich asset thumbnails, SVG/3D, audio/video composition/export and local AI runtimes remain future work. The latest cloud build is being checked; no APK is verified until build, tests and artifact upload all pass.
