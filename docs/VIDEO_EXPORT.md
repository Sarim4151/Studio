# Procedural MP4 export

## Implemented

- The editor exposes Export MP4 and uses Android's document picker to choose the destination.
- VideoExportValidator checks project dimensions, even YUV420 dimensions, frame rate, scene durations and unsupported media tracks before encoding.
- Mp4VideoExporter renders scenes in order with the existing ProceduralGraphicRenderer, encodes H.264 with MediaCodec, and writes an MP4 using MediaMuxer.
- Supported scene content includes procedural vector/text graphics, deterministic particle emitters, skeletal/weighted character meshes, frame-by-frame drawing tracks, camera motion and the renderer's supported color effects.
- Frames are rendered and encoded sequentially. A single ARGB bitmap, pixel array and reusable YUV420 buffer are reused; the complete video is never buffered in RAM.
- Encoder selection checks for H.264 hardware/software codecs advertising planar, semi-planar or flexible YUV420 input. Unsupported devices fail with a clear error rather than silently using a wrong pixel format.
- Progress is reported to the editor; coroutine cancellation is checked between frames and encoder/file/bitmap resources are released in finally.
- Output is capped at 1920×1080, even dimensions, 1–60 fps and two hours by preflight. Actual sustainable speed depends on the device's encoder and scene complexity.

## Explicit limitations

This is a first procedural-video export, not the final compositor/export engine.

- Imported video clips, image timeline clips and audio clips are rejected by preflight. They are not silently omitted, but are not yet composited or muxed.
- Timeline clip start/end, track ordering, track opacity/blend modes and layer visibility are not yet applied to the rendered procedural scene. Scene-level procedural elements, rigs, drawings, particles, camera and effects are rendered.
- No audio track, subtitles, chapter metadata, custom bitrate/codec selector, HDR, 4K, or AV1 export is included.
- This direct exporter writes one MP4. It does not yet use the five-minute segment plan, resumable per-segment checkpoints, stitching, output validation or seam inspection.
- The YUV converter supports planar and semi-planar 4:2:0 byte buffers and flexible YUV420 Image input. Devices exposing only surface-input encoders or other color formats are currently unsupported.
- No claim is made about real-time rendering or sustained 1080p performance until tested on the CMF Phone 1.

## Validation

Pure Kotlin tests cover YUV420 buffer sizing, luma conversion, invalid dimensions and export preflight. A successful Android build and on-device MP4 playback are still required to certify the MediaCodec path on the target phone.
