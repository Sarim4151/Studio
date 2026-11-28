# Asset pipeline and procedural graphics

## Non-negotiable direction

Studio does not depend on AI image generation. There is no Stable Diffusion, image-diffusion, or video-diffusion requirement in the core application. Visual content comes from (1) assets acquired from online providers using permitted APIs/download mechanisms and (2) graphics generated deterministically by Studio's own procedural animation/composition engine.

This is a product architecture decision, not merely a temporary optimization.

## Current implementation

- App-private asset catalogue and original-file storage.
- SHA-256 checksum calculation and duplicate detection.
- Creator, provider, source page, licence, attribution and restriction metadata.
- Android system DownloadManager queue; downloads continue outside the editor process.
- Completion recovery/import when the editor is reopened or the user checks downloads.
- Online all-source search UI for Wikimedia Commons, Openverse, NASA, Library of Congress, Art Institute of Chicago, The Metropolitan Museum of Art, and Cleveland Museum of Art.
- Local file import using Android's document picker.
- Procedural Canvas preview with editable circle and text elements.

The online search and download components are an initial implementation. They still need cloud-build verification, real-provider tests, richer thumbnail previews, failure/retry UI, and a complete asset-library browser.

## Asset categories

- Raster: JPEG, PNG, WebP, AVIF where supported.
- Vector: SVG and Studio-native vector primitives.
- Video: formats supported by Android MediaExtractor/MediaCodec on the target device.
- 3D: glTF/GLB and associated textures, introduced after the 2D pipeline is stable.
- Audio: narration, music, ambience and sound effects with verified provenance.
- Typography: bundled or imported fonts with redistribution rights.
- Procedural: shapes, paths, diagrams, graphs, particles, text, grids, waveforms, maps and reusable motion templates.

## Provider integration

Current adapters:
- Wikimedia Commons — file metadata, creator and licence fields.
- Openverse — aggregated openly licensed images; retain item-specific licence and attribution.
- NASA Image and Video Library — image metadata and original media URL resolution; retain NASA usage review notes.
- Library of Congress — item-specific rights statements.
- Art Institute of Chicago — public-domain artwork and IIIF images.
- The Metropolitan Museum of Art — records filtered and rechecked for public-domain status.
- Cleveland Museum of Art — CC0-designated image records.
- Poly Haven — CC0 HDRIs, PBR texture archives and 3D models. The API requires a distinctive User-Agent and visible "Powered by Poly Haven" credit. The adapter prefers 2K/4K assets rather than enormous 16K+ downloads.

Next providers to evaluate:
- ambientCG v3 for PBR materials, HDRIs, 3D models and other textures.
- Kenney for downloadable 2D/3D asset packs.
- Google Fonts for font metadata and licensed font files.
- Freesound for sound effects after the user supplies an API credential; API access requires a key and its API terms differ from the licences on individual sounds.
- Smithsonian Open Access, Europeana, Rijksmuseum, National Gallery of Art, NOAA, USGS and GBIF.
Each provider must use a documented API or permitted download mechanism, record provenance and rate limits, and expose rights/restrictions before acquisition.

A search result is not automatically cleared for every use. Preserve unknown licence status as unknown rather than silently treating it as commercial-use safe.

## Asset lifecycle

1. Search provider catalogues and normalize result metadata.
2. Show metadata and source link before acquisition.
3. Queue HTTPS downloads through Android DownloadManager.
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

Implemented primitives: rectangle, rounded rectangle, ellipse, line and text. The current editor exposes circle and text creation. Next additions: SVG paths, charts, scientific plots, particle emitters, masks, blend modes, gradients, shaders and 3D objects.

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
