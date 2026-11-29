# Studio Development Phases

The phases are an implementation sequence, not claims of completion. Each phase should deliver real connected functionality, preserve editability and include regression coverage. GitHub Actions build and unit-test runs are currently enabled; device-level verification remains a separate gate.

## Phase 0 — Stabilize the baseline (CI build and unit tests passing)
- [x] Repair identified Kotlin compile-error sources (committed, awaiting build verification).
- [x] Strengthen export preflight checks for malformed clips.
- [x] Continue source-level auditing and patch clear defects without speculative changes (found and fixed the unbenchmarked-device policy mismatch; regression test added, execution pending).
- [x] Verify debug APK compilation and the complete unit-test suite through GitHub Actions (Phase 3 run #974 also passed).

## Phase 1 — Production pipeline foundation (source implementation and CI verification complete; device verification pending)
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
- [x] Compile and execute Phase 1 regression tests in the complete GitHub Actions unit-test suite.\n- [ ] Verify export, interruption recovery and provenance sidecars on-device; SAF-provider behaviour remains pending.

## Phase 2 — Automatic director and research workflow (source implementation and CI verification complete; device verification pending)
- [x] Connect research discovery to generated production scripts and attach relevance-based source leads to narration beats; keep fact-check status NOT_REVIEWED.
- [x] Expand free research coverage to Wikimedia extracts, OpenAlex scholarly metadata/abstracts, and Europe PMC open-access PMC articles. Europe PMC retrieval requires an explicit open-access flag and PMCID; bounded full-text XML is extracted from the article body, references/tables/figures are excluded, and retained excerpts are capped at 10,000 characters. Provider requests use HTTPS, bounded response sizes/timeouts and an explicit trusted-host policy. This is open-access article ingestion, not arbitrary-web crawling or bulk harvesting.
- [x] Claim review workflow: user key points, sentence/semicolon-split narration candidates, and model-assisted semantic claim candidates are kept as separate unverified review items. Model candidates must lexically match a narration beat; citations and review states supplied by a model are discarded. Every claim remains NOT_REVIEWED until a human attaches a source and reviews the original context.
- [x] Claim-to-source comparison cues show matched/missing vocabulary and a coverage percentage for the three closest research leads. These cues are navigation aids only; they do not infer entailment, contradiction, causality or truth. Human source inspection remains mandatory.
- [x] Deterministic script/beat planning and storyboard tied to timeline scene IDs, with deterministic research-assisted fallback if an online or local AI provider fails. Fallback and research limitations are recorded in project audit notes.
- [x] Connect configurable online OpenAI-compatible HTTPS providers. Endpoint/model settings stay local, API keys are transient, redirects are disabled, obvious secret-bearing query parameters are rejected, and structured output is validated before use. The brief is sent only after the user presses Generate.
- [x] Add an actual on-device LiteRT-LM provider using Google's Android Kotlin runtime (litertlm-android:0.18.0). The project Kotlin toolchain is aligned to 2.3.0 for runtime metadata compatibility. Users can open the recommended Qwen3-0.6B LiteRT-LM download and import a .litertlm file into app-private storage; model weights are not packaged in the APK. Imports are size-bounded and preserve the previous model until the replacement is complete. Inference uses the CPU backend, runs on an IO dispatcher, requires at least 3 GB currently available RAM, and closes conversation/engine resources after generation. A separately configured localhost OpenAI-compatible endpoint remains available as another local option. Model compatibility and performance on the CMF Phone 1 still require device verification.
- [x] Sanitize model actions into PROPOSED-only, user-approval-required actions; validate JSON-object payloads and limits; expose approve/reject controls. Register and connect three deterministic app tools: CREATE_SCENE, ADD_LAYER, and SET_CAMERA. Execution is possible only after explicit approval and validates target IDs, duration/frame ranges, layer counts, camera bounds and keyframe limits. Other action types remain visibly non-executable proposals.
- [x] Compile and execute Phase 2 regression tests in GitHub Actions run #962 (build, tests and artifacts passed).\n- [ ] Verify online/local provider operation, LiteRT-LM model loading and memory behaviour on the CMF Phone 1, Europe PMC ingestion, claim-review UI, approved action execution and fallback behaviour on-device.

Phase 2 source work now includes remote and genuine on-device LLM provider paths, local model import and eligibility safeguards, open-access paper ingestion, model-assisted compound-claim candidates, transparent lexical evidence cues, deterministic fallback and three approval-gated production tools. No model is bundled in the APK and no free hosted inference endpoint is promised. The recommended Qwen3-0.6B model is downloaded separately from Hugging Face under its Apache-2.0 model card; it is approximately 586 MB. The local runtime uses CPU conservatively and is gated on 3 GB available RAM. Research discovery uses free public APIs; it never marks claims verified. Lexical overlap is not evidence strength, and compound assertions expressed implicitly or without clear clause boundaries can still require manual splitting. No arbitrary web crawler or full automatic truth-verification engine is claimed. Official Google LiteRT-LM was selected over custom native inference code; Europe PMC and OpenAlex provide established free research APIs, so no additional scraping dependency was justified. Regression tests and debug APK compilation passed in GitHub Actions run #962. Device runtime, model loading, and real provider interactions remain unverified.

## Phase 3 — Asset discovery and visual library
- [x] Integrate multiple free-source catalogues (Wikimedia, Openverse, NASA, Library of Congress, Art Institute of Chicago, The Met, Cleveland Museum of Art, Pexels, Pixabay, Poly Haven and others) with provider-specific licence, attribution and restriction metadata.
- [x] Add scene-specific asset matching, bounded relevance scoring, duplicate avoidance and explicit fallback/audit notes.
- [x] Add cached online thumbnails and local-library previews; Coil handles image loading and cache reuse without eagerly decoding full originals.
- [x] Add SHA-256 deduplication, bounded SAF/remote imports, HTTPS-only redirect validation, streamed byte caps and stale temporary-file cleanup.
- [x] Recover completed Android DownloadManager imports and prune only definitively failed or missing download records.
- [x] Protect offline originals referenced by timeline clips, scene images, drawing identity references and character artwork; coordinate project saves with deletion, retain shared originals and fail closed on unreadable project data or unsafe filesystem paths.
- [x] Improve relevance ranking with image-header dimensions, source-resolution scoring and project-aspect-ratio matching for landscape and portrait compositions; unknown dimensions remain neutral for older library records.
- [x] Persist Director shot descriptions and visual elements as backward-compatible scene search hints; include their distinct terms in scene asset ranking alongside headline/title relevance and frame-fit scoring. Regression tests verify hint persistence, scene isolation and shot-specific asset placement.
- [ ] Verify real provider downloads, preview/cache behaviour and safe deletion on the CMF Phone 1. This remains a device-only Phase 3 gate.

## Phase 4 — Editable timeline and motion engine

### Core editor and motion functionality
- [x] Preserve automatic topic-to-video generation as the primary workflow alongside the touch-first manual editor.
- [x] Add quick-add/import entry points for image, video, audio, text, vector and drawing lanes.
- [x] Implement timeline clip selection, direct drag-to-move, trim-in/trim-out, split, delete, frame nudging, duration changes, visibility, track mute/lock and layer visibility/lock operations.
- [x] Keep image timeline clips linked to their renderable scene images through move, trim, split, delete and keyframe edits; splitting preserves the image's interpolated entrance pose and rebases clip-local keyframes.
- [x] Resolve video clips against scene-local timeline frames, source in-points, playback rate, track mute, layer visibility, clip visibility, source duration and clip-local transform/opacity keyframes.
- [x] Add clip-local keyframe authoring for position X/Y, scale X/Y, rotation and opacity, with visible timeline markers and LINEAR / EASE_IN / EASE_OUT / EASE_IN_OUT interpolation controls.
- [x] Add reusable clip motion presets: fade in/out, left/right pan, zoom in/out and rotate-in; presets remain editable keyframes rather than baked effects.
- [x] Add eased camera interpolation while preserving linear defaults for existing projects.
- [x] Keep scene frame stepping, playhead scrubbing, playback clock and preview resolution/frame-rate adaptation bounded by device policy.
- [x] Keep editor history/autosave and JSON compatibility for all newly added optional/defaulted model fields.
- [ ] Verify touch gestures, preview/export parity, sustained playback and memory behaviour on the CMF Phone 1. This is a physical-device gate and cannot be certified by CI.
- [ ] Full visual redesign and further KineMaster-inspired presentation refinements remain intentionally paused; no proprietary assets or branding are used.

Phase 4 source implementation is complete pending GitHub Actions verification. The editor uses the existing native Compose/Canvas, MediaCodec and MediaMetadataRetriever stack; no external repository or new runtime dependency was required. CI verifies compilation and deterministic unit tests, not device-level playback/export performance.

## Phase 5 — Audio, narration and accessibility (partially integrated; device verification pending)
- [x] Local/offline Android TTS narration synthesis, consistent voice/rate within a synthesis session, scene-linked WAV clips and editable timeline controls for gain, pan, mute and fades.
- [x] Segmented master-timeline PCM mixing, bounded file-backed decoding, AAC-LC encoding and audio/video mux; narration and soundtrack continue across segment boundaries.
- [x] Generate editable timed caption clips for synthesized scene narration. Captions wrap into two-line chunks, are linked to TEXT timeline clips, preserve all words and divide the measured synthesized-audio duration across chunks proportionally by word count. Source-free linked TEXT clips pass export preflight, and linked graphic visibility follows clip, track mute and layer visibility.
- [ ] Integrate automatic side-chain ducking and normalization into master export; the existing side-chain and RMS utilities remain foundations, not automatic export features.
- [ ] Sound sourcing with licence/provenance and no copyrighted audio use; multi-track synchronized preview, accurate word-level subtitle timing, comprehensive A/V sync checks and physical-device verification remain outstanding.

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
- The automatic script can be generated by a remote HTTPS provider, a localhost OpenAI-compatible server, or the integrated LiteRT-LM on-device runtime with a separately downloaded/imported model. Studio bundles the runtime dependency, not model weights. The recommended Qwen3-0.6B model is approximately 586 MB and requires at least 3 GB of currently available RAM under the conservative CPU path. Actual model load, speed and thermal behavior remain unverified on the CMF Phone 1.
- Research links and claim-to-source percentages are lexical navigation cues, not entailment or truth assessments. Europe PMC open-access PMC records can supply bounded article-body excerpts; Wikipedia and OpenAlex supply bounded extracts/abstracts. Every claim remains unverified until a human cites and reviews the original context. Model-assisted claim splitting and deterministic semicolon splitting help, but implicit or linguistically complex compound assertions can still require manual correction.
- Sourced VIDEO timeline clips are now decoded and composited as full-scene footage between the first/background graphic and scene foreground content in MP4 export. Overlapping video tracks are currently painted in scene track-list order, and decoder state is isolated by track-plus-clip identity. The renderer does not yet interleave video with individual image/vector/character layers, apply clip keyframes/transforms, or offer a unified per-layer z-order; unsupported clip types still block export. This first compositor path has not been device-tested.
- Short-form single-file export does not mux narration/audio. Narrated automatic exports are routed through segmented AAC mixing and stitching.
- GitHub Actions debug APK builds and unit tests have passed through run #974. Device installation, SAF behaviour, sustained rendering and runtime model/provider verification remain outstanding.
- The workload benchmark is a short synthetic 640×360 renderer/encoder/decoder sample using a temporary generated MP4, not a full project export or representative footage compatibility test. It must not be treated as a certified 1080p sustained-render score.

## Execution rules
- Do not claim a phase complete unless its connected implementation is inspected and verified.
- Prefer established free/open components after licensing, build and suitability checks.
- Avoid on-device image generation; keep optional services non-essential.
- Work directly on `main`; after each source increment, inspect and wait for GitHub Actions build/tests before another source commit.
