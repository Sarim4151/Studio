# Asset pipeline and procedural graphics

## Non-negotiable direction

Studio does not depend on AI image generation. There is no Stable Diffusion, image-diffusion, or video-diffusion requirement in the core application. Visual content comes from (1) assets acquired from online providers using permitted APIs/download mechanisms and (2) graphics generated deterministically by Studio's own procedural animation/composition engine.

This is a product architecture decision, not merely a temporary optimization.

## Asset categories

- Raster: JPEG, PNG, WebP, AVIF where supported.
- Vector: SVG and Studio-native vector primitives.
- Video: formats supported by Android MediaExtractor/MediaCodec on the target device.
- 3D: glTF/GLB and associated textures, introduced after the 2D pipeline is stable.
- Audio: narration, music, ambience and sound effects with verified provenance.
- Typography: bundled or imported fonts with redistribution rights.
- Procedural: shapes, paths, diagrams, graphs, particles, text, grids, waveforms, maps and reusable motion templates.

## Provider integration

Use provider APIs or explicitly permitted download mechanisms. Initial provider adapters to evaluate include NASA APIs, Wikimedia Commons, Openverse, Poly Haven, Kenney, Google Fonts and Freesound. Each provider must have its own adapter and terms/rate-limit notes; do not scrape sites or bypass access controls.

A search result is not automatically downloadable or cleared for every use. Before an asset is offered for production, capture the provider's available attribution/licence/creator/source information. Preserve unknown licence status as unknown rather than silently treating it as free for commercial use.

## Asset lifecycle

1. Search provider catalogues and normalize result metadata.
2. Show thumbnail/metadata and source link before acquisition.
3. Queue downloads with pause/resume/retry where the provider and transport support it.
4. Verify completion, MIME type, file size and checksum.
5. Store the original file in app-managed storage; do not load full assets into RAM just to catalogue them.
6. Generate small thumbnails asynchronously.
7. Persist provenance and licence metadata beside the asset record.
8. Reuse the local copy offline and deduplicate by checksum.
9. Allow removal of cached originals while retaining project references and a missing-asset state.

## Provenance record

Every imported/downloaded asset should retain:
- Stable Studio asset ID.
- Original provider and source URL.
- Creator/author where available.
- Title and description.
- Licence identifier and licence URL, or an explicit unknown state.
- Attribution text and restrictions where supplied.
- Acquisition timestamp.
- Local relative path, MIME type, byte size and SHA-256 checksum.
- Whether the file is original, transformed, or generated procedurally.

## Procedural graphics

Procedural assets are editable instructions, not pre-rendered full-resolution bitmaps. Store primitive parameters, vector paths, text, colors, timing and animation curves in the project. Render at preview or export resolution only when needed.

Initial primitives: rectangle, rounded rectangle, ellipse, line, path, text and image/video placement. Later additions: SVG paths, charts, scientific plots, particle emitters, masks, blend modes, gradients, shaders and 3D objects.

Animation must be deterministic: a scene rendered at time t must produce the same output regardless of which frame was rendered before it. Use bounded caches and frame-at-a-time export.

## Device memory policy

- Keep originals on disk and thumbnails small.
- Decode only visible/needed assets.
- Use downsampled previews and release decoded buffers when no longer referenced.
- Reuse renderer buffers and cap bitmap/texture caches.
- Stream video/audio and export frames; never decode an entire long video into memory.
- Do not load generative image models.
- Profile on the CMF Phone 1 before setting cache limits or claiming performance.

## Sound policy

Do not use copyrighted sounds. Use original recordings, public-domain material, or assets whose individual licences permit the intended use. Keep source and attribution records.
