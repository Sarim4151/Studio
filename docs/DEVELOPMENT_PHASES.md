# Studio Development Phases

The phases are an implementation sequence, not claims of completion. Each phase should deliver real connected functionality, preserve editability and include regression coverage. Builds remain deferred while the user's billing constraint is active.

## Phase 0 — Stabilize the baseline (active)
- [x] Repair identified Kotlin compile-error sources (committed, awaiting build verification).
- [x] Strengthen export preflight checks for malformed clips.
- [ ] Continue source-level auditing and patch clear defects without speculative changes.
- [ ] Verify compilation and tests when builds become available.

## Phase 1 — Production pipeline foundation (next / begun)
- [ ] Define consistent project/scene/shot time boundaries and clip validation.
- [x] Bind generated storyboard scene IDs to their corresponding editable timeline scene IDs; regression assertion added (verification pending).
- [ ] Continue improving scene-aware visual composition and metadata.
- [ ] Ensure imported assets are safely attached, provenance preserved, and graceful fallback reported.
- [x] Add manifest structure checks before reusing render checkpoints (build/test verification pending).
- [x] Expand render-segment planner regression coverage for duplicate/out-of-range boundaries and short final segments (verification pending).
- [ ] Verify interrupted-render recovery and output cleanup end to end.

## Phase 2 — Automatic director and research workflow
- [ ] Research ingestion, source citation and claim-to-source traceability.
- [ ] Script/beat planning and storyboard tied to timeline scene IDs.
- [ ] Safe director action proposals, validation and execution with bounded tools.

## Phase 3 — Asset discovery and visual library
- [ ] Provider adapters, quality filtering, attribution/licence metadata, resilient downloads.
- [ ] Scene-specific matching, previews, offline caching, deduplication.
- [ ] Asset fallback disclosure.

## Phase 4 — Editable timeline and motion engine
- [ ] Timeline editing, keyframe controls, track/layer operations and playback.
- [ ] Motion presets, camera animation, transitions, visual hierarchy and scene composition.
- [ ] Preview performance and device memory constraints.

## Phase 5 — Audio, narration and accessibility
- [ ] Narration workflow, timed captions, audio mixing, fades and ducking.
- [ ] Sound sourcing with licence/provenance and no copyrighted audio use.
- [ ] Audio/video sync and timing checks.

## Phase 6 — Rendering, long-form and recovery
- [ ] Segment rendering, resume/retry, integrity checks, final stitch and mux.
- [ ] Thermal/memory-aware rendering and progress reporting.
- [ ] Export QA and cleanup of temporary files.

## Phase 7 — Integration, polish and verification
- [ ] End-to-end production workflow, UI polish and failure states.
- [ ] Device profiling and compatibility.
- [ ] Build/test verification and release readiness.

## Execution rules
- Do not claim a phase complete unless its connected implementation is inspected and verified.
- Prefer established free/open components after licensing, build and suitability checks.
- Avoid on-device image generation; keep optional services non-essential.
- Work directly on `main`; don't trigger CI builds while the billing limit is active.
