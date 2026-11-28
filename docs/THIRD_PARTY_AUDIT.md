# Third-party Android code audit

Audit date: 2026-11-28

This is a source-level preliminary audit of the candidate repositories. It is not a build or on-device compatibility certification. No third-party source has been copied into this repository yet.

## Summary

| Candidate | Licence | Architecture evidence | Preliminary role |
|---|---|---|---|
| KinetiFrame | Apache-2.0 | Multi-module Android app; pure-Kotlin core; deterministic animation engine; bounded shared bitmap cache; separate actor/studio/media modules; host/device test tasks | Leading candidate for animation/project/rigging foundation |
| OpenCut | MIT | Single Android app module; project/timeline model; OpenGL ES 2.0 compositor; shared preview/export rendering; MediaCodec + MediaMuxer pipeline; audio mixer | Candidate source for video timeline, compositor, audio and export |
| MotionForge | MIT | Android Compose app; Canvas composition renderer shared by preview/export; JSON project model; frame-by-frame MediaCodec/EGL MP4 export | Candidate for selective motion-graphics ideas or modules; not sufficient alone |

## KinetiFrame — source findings

Repository: https://github.com/DonnC/kinetiframe

- Gradle includes `:app` plus `:core`, `:engine`, `:data`, `:media`, `:actors`, `:studio`, `:presentation`, and `:designsystem`.
- `:core` owns immutable project/actor documents, codecs, validation, geometry, and small service contracts. It explicitly does not own files, bitmaps, or Activities.
- `:engine` is documented as Android/Compose-free animation math. It includes IK, world transforms, pose/artwork editing, deformation, motion composition/presets, camera shots, and a bounded shared bitmap cache.
- The engine documentation states that frame sampling is deterministic from inputs and time, not dependent on which frame was previously previewed.
- App dependencies show that the project already composes the core, engine, data, media, actors, and studio modules.
- The Gradle verification task includes formatting, architecture checks, unit tests, lint, and compilation of instrumentation tests.
- The app uses a custom Gradle convention-plugin setup and a recent Android/Kotlin toolchain (version catalog currently declares AGP 9.5.1 and Kotlin 2.4.21). This needs to be checked against the build environment available to this project before import.
- The manifest includes audio recording for voice-over and legacy storage permission capped at API 28. It otherwise relies on modern scoped storage/export flows.
- Apache-2.0 allows adaptation and redistribution subject to its licence, notice, attribution, and modified-file requirements.

Risks / checks before adoption:
- Confirm the actual minSdk/compileSdk from convention plugins and test with the chosen JDK/Gradle/Android SDK.
- Inspect renderer and export code paths, not only engine math.
- Benchmark bitmap/texture use and sustained export on the CMF Phone 1.
- Assess how well its current document model represents general motion-graphics layers, text, vector shapes, masks, effects, and multi-track audio/video.

## OpenCut — source findings

Repository: https://github.com/zaitxcode/opencut

- Gradle currently includes a single `:app` module.
- The README describes project JSON persistence, multi-track canvas/audio/video/effect/sticker/text/overlay tracks, trimming/splitting/duplication, keyframes, filters, effects, transitions, crop and transform controls.
- Its documented preview path uses an OpenGL ES 2.0 compositor; the exporter uses the same composition logic for H.264 MediaCodec output and AAC audio mixed into MP4 via MediaMuxer.
- Its asset provider contract requires a non-empty licence field and rejects remote assets without licence information.
- App build configuration declares Java 21 source/target compatibility. Its current Android SDK/minSdk values are supplied through its version catalog and must be checked at integration time.
- MIT licence is permissive, requiring preservation of the copyright and permission notice in copies/substantial portions.

Risks / checks before adoption:
- It is a single application module, so selective extraction will require separating app/UI concerns from model, renderer, media, and export code.
- Verify whether its project model can represent rigged actors, frame drawings, reusable symbols, vector paths, nested compositions, masks, and effect graphs.
- Validate GPU texture limits, video decoder concurrency, audio synchronization, and export memory on the target phone.
- Review provider and asset code before adapting it to a multi-provider asset browser.

## MotionForge — source findings

Repository: https://github.com/Rustys90/motionforge

- README describes an Android Compose editor with a portable JSON project model, composition/layer/keyframe data, easing curves, a Canvas composition renderer shared by preview and export, and MP4 export using MediaCodec/EGL input surfaces.
- Its documented features include text, shapes, images, video, blend modes, keyframes, easing, undo/redo, and GIF export.
- The README explicitly lists no audio export, no expressions/plugins, and no 3D.
- Its manifest sets `android:largeHeap="true"`. This is not proof of high memory use by itself, but it is a warning to inspect allocation and memory behavior carefully for a 6 GB device.
- MIT licence permits reuse subject to retaining the notice.

Risks / checks before adoption:
- Inspect per-frame bitmap allocation/recycling in the exporter and cache bounds.
- Do not rely on the advertised feature list as evidence of memory suitability.
- No audio export means it cannot serve as the sole production pipeline.

## Preliminary architecture recommendation

Do not combine three complete Android applications. Their project schemas, UI ownership, rendering APIs, dependency versions, and export lifecycles differ.

The current leading direction is:
1. Evaluate KinetiFrame as the host project/animation engine because its project model and animation core are already modular and its engine documents deterministic sampling and bounded caches.
2. Extract/adapt only the OpenCut components that solve concrete gaps—especially multi-track timeline semantics, compositor operations, audio mixing, and MediaCodec/MediaMuxer export—after checking source-level dependencies.
3. Use MotionForge as a reference or selectively reuse small MIT-licensed components where they provide a clear benefit.
4. Define a Studio-owned project interchange/adapter layer so imported upstream code does not dictate every future feature or lock the app into incompatible document models.

This remains a recommendation, not a final foundation selection. A build and device benchmark are required before committing to the host.

## Next audit tasks

- Inspect the exact minSdk/compileSdk and Gradle convention plugins in KinetiFrame.
- Trace KinetiFrame project serialization, drawing, actor renderer, compositor, audio, and video export from UI action to output.
- Trace OpenCut Segment/Track model, FrameComposer, PreviewRenderer, ExportEngine, AudioMixer, and cancellation/resource cleanup.
- Inspect MotionForge CompRenderer and Mp4Exporter allocation lifecycle.
- Establish a clean baseline build on the current Android toolchain before importing code.
- Build a tiny real-device render benchmark: animated text + vector shapes + image + video layer + audio, 720p preview and 1080p export, with peak memory and thermal behavior recorded.

## Import policy

Before importing any file, record the upstream repository, commit SHA, source path, licence, and whether the file was modified. Retain required notices and add a `THIRD_PARTY_NOTICES.md` when source is adopted. Do not claim that upstream assets or external media are commercially cleared unless their individual terms support that claim.
