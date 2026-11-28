# Architecture decisions

## Scope boundary

This repository is for a standalone Android application only. It must not be merged with, or treated as a continuation of, `AnimeScienceStudio_Next`.

## Product requirements

The application is intended to be a universal, editable, Android motion-graphics and animation studio. Science documentaries are the initial content focus, not a restriction on supported genres.

The end-to-end assisted workflow should eventually cover:
1. Topic research and fact-checking.
2. Script, storyboard, scene breakdown, and shot planning.
3. Search, preview, download, verification, caching, and reuse of media assets.
4. Original artwork creation, including genuine frame-by-frame drawings where needed.
5. Skeletal/mesh-based animation as well as frame-by-frame animation.
6. Timeline editing, typography, keyframes, easing, camera moves, particles, compositing, effects, and transitions.
7. Narration, subtitles, music/SFX, audio mixing, and video export.
8. Editable project saving, recovery, checkpoints, and repeatable rendering.

These are product goals, not claims that the current repository already implements them.

## Reuse-first strategy

Do not build a new renderer, animation engine, timeline, audio mixer, or video encoder from scratch if a suitable maintained project/library can be integrated.

Candidate audit:
- KinetiFrame: promising Android-native animation and character/rigging foundation. Audit its module boundaries, project schema, rendering, cache behavior, exporter, tests, and current build requirements.
- OpenCut: promising Android timeline/compositor/audio/video-export source. Audit whether its timeline and compositor can represent the scene/layer/effect graph required by this product.
- MotionForge: promising compact Android motion-graphics reference or selective MIT-licensed code source. Audit renderer allocation behavior, export path, project schema, and tests.

Do not merge whole applications blindly. Prefer one coherent host application and selectively integrate compatible modules behind stable interfaces. Preserve upstream notices and licences; record provenance for all imported code and downloaded assets.

## Device constraints

Reference device: CMF Phone 1, 6 GB RAM, Android 16, MediaTek Dimensity 7300, Mali-G615.

Engineering requirements:
- Bounded bitmap, texture, and frame caches.
- Release GPU/native resources deterministically.
- Avoid holding full-resolution intermediate frames for long sequences.
- Stream frames through export where possible.
- Sequentially load/unload AI models; quantize and cap context where supported.
- Progressive low-resolution preview and adaptive render quality.
- Checkpoint/resume long renders and asset downloads.
- Thermal-aware throttling and graceful cancellation.
- Benchmark on-device before claiming a target resolution, frame rate, or render duration.

Initial targets: 720p editing preview, 1080p final export, 24 fps baseline, with 30 fps as an optional tested mode. These are targets to validate, not guarantees.

## Asset and sound policy

Support discovery and caching of suitable raster/vector images, transparent images, textures, diagrams, maps, fonts, icons, 3D assets, video, and audio from legitimate providers. Track source URL, creator/provider, licence, acquisition date, attribution requirements, and known restrictions. Respect provider APIs, terms, and rate limits. Do not claim commercial clearance without evidence.

Do not use copyrighted sounds. Prefer original, public-domain, or appropriately licensed audio and preserve provenance.

## AI execution model

The core editor must remain useful offline. Online services may supplement research or generation but must not be required for essential editing/export or require paid keys for the basic workflow. Verify that AI components are connected to production workflows, not only tests or demos.

## Quality gates

A capability is not complete merely because a UI control exists. Verify the full path from user action through production implementation to saved project/output. Include tests for serialization, deterministic rendering where feasible, resource cleanup, cancellation/resume, and real-device performance.
