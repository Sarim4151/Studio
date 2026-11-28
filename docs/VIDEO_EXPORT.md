# Procedural MP4 export

## Implemented

- The editor exposes Export MP4 and uses Android's document picker to choose the destination.
- VideoExportValidator checks project dimensions, even YUV420 dimensions, frame rate, scene durations and unsupported media tracks before encoding.
- Mp4VideoExporter renders scenes in order with the existing ProceduralGraphicRenderer, encodes H.264 with MediaCodec, and writes an MP4 using MediaMuxer.
- Supported scene content includes procedural vector/text graphics, provenance-linked animated image layers, deterministic particle emitters, skeletal/weighted character meshes, frame-by-frame drawing tracks, camera motion and the renderer's supported color effects.
- Frames are rendered and encoded sequentially, with BT.709 limited-range YUV conversion for HD and BT.601 for smaller output sizes. A single ARGB bitmap, pixel array and reusable YUV420 buffer are reused; the complete video is never buffered in RAM.
- Encoder selection checks for H.264 hardware/software codecs advertising planar, semi-planar or flexible YUV420 input. Unsupported devices fail with a clear error rather than silently using a wrong pixel format.
- Progress is reported to the editor; coroutine cancellation is checked between frames and encoder/file/bitmap resources are released in finally.
- Output is capped at 1920×1080, even dimensions, 1–60 fps and two hours by preflight. Actual sustainable speed depends on the device's encoder and scene complexity.

## Explicit limitations

This is a first procedural-video export, not the final compositor/export engine.

- The renderer composites scene-level procedural graphics and `SceneImage` layers, including image clips linked to those layers. It still does not decode/composite imported video clips or arbitrary unlinked timeline image/text clips; preflight rejects unsupported clips rather than silently omitting them. The segmented path separately supports sourced audio clips through the AAC master-track mixer described below. The quick single-file video-only export rejects audio clips.
- General timeline clip start/end, track ordering, track opacity/blend modes and layer visibility are not yet applied to all rendered scene content. SceneImage has its own frame range, transform and opacity; other scene-level procedural elements, rigs, drawings, particles, camera and effects are rendered.
- No audio track, subtitles, chapter metadata, custom bitrate/codec selector, HDR, 4K, or AV1 export is included.
- The editor now also offers Segmented render: choose a folder for intermediate sections and a final MP4 destination. SegmentedRenderCoordinator uses the existing scene-aware planner, saves an atomic manifest/checkpoint after each section, records SHA-256 checksums, verifies dimensions/duration, skips verified completed segments on resume, and stitches them with Mp4SegmentStitcher. If sourced audio clips exist, it decodes them to disk-backed PCM, mixes the complete master timeline once, encodes AAC-LC, and muxes that soundtrack into the stitched video so music/narration do not restart at segment boundaries.
- The stitcher stream-copies tracks only when segment formats and codec-specific data match, shifts timestamps by the master frame offsets, and checks that each segment contains its declared video frame count. Incompatible segments fail instead of being silently re-encoded.
- The segmented path now includes basic PCM16 source decoding, gain/pan/fade/playback-rate mixing and AAC-LC muxing. It still lacks EBU R128 loudness compliance, side-chain integration into the export pass, automatic seam visual inspection, comprehensive A/V sync validation, and a fallback re-encode path for incompatible segment formats.
- The YUV converter supports planar and semi-planar 4:2:0 byte buffers and flexible YUV420 Image input. Devices exposing only surface-input encoders or other color formats are currently unsupported.
- No claim is made about real-time rendering or sustained 1080p performance until tested on the CMF Phone 1.

## Validation

Pure Kotlin tests cover YUV420 buffer sizing, luma conversion, invalid dimensions and export preflight. A successful Android build and on-device MP4 playback are still required to certify the MediaCodec path on the target phone.
