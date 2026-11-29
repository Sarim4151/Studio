# Studio Development Phases

The phases are an implementation sequence, not claims of completion. Each phase should deliver real connected functionality, preserve editability and include regression coverage. Builds remain deferred while the user's billing constraint is active.

## Phase 0 — Stabilize the baseline (active)
- [x] Repair identified Kotlin compile-error sources (committed, awaiting build verification).
- [x] Strengthen export preflight checks for malformed clips.
- [x] Continue source-level auditing and patch clear defects without speculative changes (found and fixed the unbenchmarked-device policy mismatch; regression test added, execution pending).
- [ ] Verify compilation and tests when builds become available.

## Phase 1 — Production pipeline foundation (source implementation complete; verification pending)
- [x] Define consistent project/scene/shot time boundaries and clip validation: export preflight now rejects duplicate scene/layer/track/clip IDs, orphan clip references, invalid source metadata, conflicting/non-finite/out-of-range clip-local keyframes; timeline keyframe edits clamp to the clip-local frame range (regression tests added, execution pending).
- [x] Bind generated storyboard scene IDs to their corresponding editable timeline scene IDs; regression assertion added (verification pending).
- [x] Improve scene-aware visual composition and metadata: match image and footage assets against each scene's main headline (not repeated topic footers), normalize common plural forms, avoid reusing one asset across multiple scenes, and choose bounded image-card layouts based on headline density (regression coverage added; execution pending).
- [x] Gate automatic image placement on recognized reuse/adaptation licences and safe app-relative paths; retain asset IDs for traceability (regression tests added, verification pending).
- [x] Validate scene-image layer references, paths and frame ranges during export preflight (verification pending).
- [x] Persist stable asset catalogue IDs on image/video/audio timeline clips and production audit notes in the project; retain through JSON save/reopen with legacy defaults. Automatic placement/search now records licence/path rejections, provider/import failures, relevance misses, selection caps, research limitations, narration failures and procedural fallbacks. Segmented exports write a SHA-256-bound JSON provenance sidecar; single-file exports attempt the same beside the selected MP4 when the document provider grants usable parent access. Reports include provider, creator, source, licence, attribution, restrictions, unresolved IDs and recovery warnings. The automatic-generation UI reports the saved audit-note count and opens a scrollable production-audit dialog for the complete notes. Single-file provenance hashing runs on an IO dispatcher; sidecar replacement keeps the previous valid report until the new report is fully written. Device-level SAF-provider verification remains pending.
- [x] Add manifest structure checks before reusing render checkpoints (build/test verification pending).
- [x] Expand render-segment planner regression coverage for duplicate/out-of-range boundaries and short final segments (verification pending).
- [x] Remove temporary segment outputs and checkpoint manifests only after the stitched final MP4 passes validation; preserve intermediates on failure (device verification pending).
- [x] Source-level interrupted-render recovery: reuse only fingerprint-matching structurally valid manifests; verify completed segment checksum and media metadata before reuse; delete partial outputs and mark failed segments for retry; preserve intermediates until stitched output and provenance sidecar are written; disclose unreadable/stale checkpoints in the export report. Device interruption and SAF-provider behaviour remain unverified.
- [ ] Compile and execute Phase 1 regression tests, then verify export, interruption recovery and provenance sidecars on-device when the billing restriction is lifted.

## Phase 2 — Automatic director and research workflow (active; connected source implementation advanced, verification pending)
- [x] Connect research discovery to generated production scripts and attach relevance-based source leads to narration beats; keep fact-check status NOT_REVIEWED (tests added, verification pending).
- [x] Claim-to-source traceability: user key points and sentence-split narration beats become separate reviewable claim candidates; common titles/abbreviations and decimal points are protected during deterministic splitting. Reviewers can attach a source explicitly, inspect a bounded excerpt preview, enter a page/section/table/paragraph locator, record reviewer notes, and mark supported/contradicted/insufficient. Bounded Wikipedia extracts and OpenAlex abstracts are stored with retrieval timestamps. Full article/paper ingestion, semantic extraction of implicit or compound factual assertions beyond sentence boundaries, and evidence-strength analysis remain outstanding. Keyword overlap is never verification (tests added, execution pending).
- [x] Deterministic script/beat planning and storyboard tied to timeline scene IDs, with deterministic offline fallback.
- [x] Connect a configurable OpenAI-compatible language-model director: remote providers require HTTPS; a separately installed on-device inference server may be reached through HTTP localhost only. The AI Director UI explains the local-server requirement; Android network security permits cleartext only to the literal localhost host. Endpoint/model configuration is stored locally, API keys remain transient, structured plans are parsed and validated, and generated narration aligns to editable scene IDs and storyboard purposes (tests added; execution pending).
- [ ] Integrate and package a genuinely on-device inference runtime/model option, with model download/storage controls, device-memory eligibility checks, and lifecycle management. Current local mode connects to a user-run localhost OpenAI-compatible server; Studio does not yet bundle or launch an inference engine/model itself.
- [x] Sanitize model actions into PROPOSED-only, user-approval-required actions; enforce JSON-object payload shape and size bounds; validate claim/script/storyboard consistency; expose proposal approve/reject controls with an explicit notice that approval does not execute anything. The allow-listed tool registry is present, but no concrete production tools are registered (tests added, execution pending).

Phase 2 now has a connected optional OpenAI-compatible HTTPS director path, structured response validation, narration/storyboard alignment, deterministic visual fallback, claim-level citations with editable locators/reviewer notes, bounded Wikipedia extracts and OpenAlex abstracts, and review-only action proposal controls. The provider is user-configured; Studio does not bundle a model or promise a free hosted inference endpoint. Remote endpoints require HTTPS; the only HTTP exception is localhost for a separately running on-device OpenAI-compatible server, enforced by Android's domain-scoped network security configuration. API keys are transient, endpoint redirects are disabled, and obvious credential-bearing query parameters are rejected. Research provider failures/empty results are recorded in project notes; a shared trusted-source URL policy blocks unsafe citations and source-opening actions. User key points and sentence-level narration candidates are composed into a bounded review queue, with every candidate left unverified. Research matching is only a relevance hint, never fact-checking. Full source-page ingestion, semantic extraction of implicit or compound factual assertions, stronger evidence comparison, a bundled on-device inference runtime, and executable registered production tools remain outstanding. No new external dependency was justified; existing Kotlin serialization/coroutines/HTTPS networking cover this phase. No build, tests or GitHub Actions were run while the billing restriction is active.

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
- [x] Add sequential MediaMetadataRetriever-based video-frame decoding and composite sourced VIDEO clips between the first/background graphic and scene foreground during MP4 rendering; use bounded aspect-preserving decode sizes, recycle each frame immediately, and release inactive decoders (source-level implementation only; device verification pending).
- [ ] Interleave video footage with individual image/vector/character layers using a unified z-ordered layer stack.
- [x] Keep decoder instances isolated by track-plus-clip identity and preserve deterministic scene track draw order (regression test added; verification pending).
- [x] Segment rendering, resume/retry, checksum and media-metadata integrity checks, final stitch and optional AAC mux (source-level implementation; device verification pending).
- [x] Add memory and severe-thermal safeguards to video-frame export and long-form AAC mixing; pause briefly for severe thermal recovery and fail safely if conditions do not recover (completed video-segment checkpoints remain resumable).
- [x] Bound retained MediaMetadataRetriever instances according to the adaptive decoder budget; overlapping footage is still decoded sequentially and may incur reopen overhead on low-memory devices.
- [x] Apply a live memory/thermal-derived segment-length cap to newly created render plans while preserving already-valid checkpoint manifests.
- [x] Prefer hardware-accelerated H.264 encoders when Android advertises support for the requested output size, frame rate and YUV420 input; fall back to compatible software encoders.
- [ ] Device-level export QA, SAF-provider compatibility and cleanup after interrupted process/device shutdown.

## Phase 7 — Integration, polish and verification
- [ ] End-to-end production workflow, UI polish and failure states.
- [x] Add runtime device inventory for CPU/ABI, RAM/heap, free storage, display modes, OpenGL ES, thermal status/headroom, battery temperature and Android-reported hardware/software video codec capabilities; expose a shareable device report.
- [x] Add an opt-in bounded workload benchmark using Studio's ProceduralGraphicRenderer, ARGB-to-YUV420 conversion, an available H.264 MediaCodec encoder and MediaMetadataRetriever decoding of a temporary self-generated MP4; persist results locally and use them to select conservative/balanced/performance policy tiers.
- [x] Apply adaptive preview playback frame pacing and render the composition into a reusable, lifecycle-managed offscreen bitmap capped by the active profile's long-edge budget; add pure dimension-policy regression tests.
- [x] Add deterministic policy-selection regression tests for memory, thermal and benchmark outcomes (tests added; execution pending).
- [ ] Validate decode throughput against representative imported footage and multiple simultaneous clips; synthetic benchmark footage does not capture all real-world codec profiles, resolutions or container behaviours.
- [ ] Build/test verification and release readiness.

## Known base limitations (do not present as complete)
- The automatic script can be generated by a user-configured remote HTTPS provider or a separately installed localhost OpenAI-compatible model server; deterministic generation remains the offline fallback. Studio does not yet bundle/launch a local inference engine or model. Research stores bounded lead extracts/abstracts, not full source-page archives or automatic claim verification.
- Research links are relevance hints based on text overlap; bounded source excerpts are context only. Claims are never automatically fact-checked or marked reviewed. User key points and sentence-level narration candidates are tracked separately, but compound clauses within one sentence may still contain multiple factual assertions that need manual splitting.
- Sourced VIDEO timeline clips are now decoded and composited as full-scene footage between the first/background graphic and scene foreground content in MP4 export. Overlapping video tracks are currently painted in scene track-list order, and decoder state is isolated by track-plus-clip identity. The renderer does not yet interleave video with individual image/vector/character layers, apply clip keyframes/transforms, or offer a unified per-layer z-order; unsupported clip types still block export. This first compositor path has not been device-tested.
- Short-form single-file export does not mux narration/audio. Narrated automatic exports are routed through segmented AAC mixing and stitching.
- Device builds and regression tests remain unverified until the billing restriction is lifted.
- The workload benchmark is a short synthetic 640×360 renderer/encoder/decoder sample using a temporary generated MP4, not a full project export or representative footage compatibility test. It must not be treated as a certified 1080p sustained-render score.

## Execution rules
- Do not claim a phase complete unless its connected implementation is inspected and verified.
- Prefer established free/open components after licensing, build and suitability checks.
- Avoid on-device image generation; keep optional services non-essential.
- Work directly on `main`; don't trigger CI builds while the billing limit is active.
