# Render pipeline foundation

## Master-project continuity

A long video is one master project, not independent episode files. One continuity profile is shared by every render segment: narrator voice/model IDs, speech rate/pitch, pronunciation profile, visual style, palette, typography, soundtrack identity, audio format and deterministic seed. The eventual speech pipeline should create a master narration track when possible and split it only at sentence/audio-safe boundaries.

## Segmentation

```kotlin
RenderSegmentPlanner.plan(
    totalFrames = durationSeconds * fps,
    targetSegmentFrames = 5 * 60 * fps,
    preferredBoundaries = sceneAndShotEndFrames,
)
```

Ranges are half-open [startFrame, endFrame), contiguous, non-overlapping and cover the full master timeline. Nearby scene/shot boundaries are preferred within a configurable tolerance. The 5-minute size is a default, not a hard limit; device profiling may recommend shorter segments.

## Checkpoint and recovery contract

- Render one segment at a time; do not hold the complete video in memory.
- Write to a temporary output and finalize/verify it before marking the segment COMPLETE.
- Persist output URI and checksum with the checkpoint.
- On restart, validate completed outputs and render only missing/invalid segments.
- Cancellation must release decoder, encoder, EGL/GL, audio and file resources.
- Stitch only after all segments pass validation. Use stream-copy concatenation only for compatible stream parameters and continuous timestamps; otherwise perform a controlled final mux/re-encode.
- Keep narration and music on the master timeline so segment boundaries do not restart either track.
- Run seam checks for A/V sync, frame continuity, audio gaps/peaks, resolution, FPS, codec, sample rate and channel layout.

The project now has a sequential MediaCodec H.264/MediaMuxer MP4 export path and a segmented coordinator that plans scene-aware ranges, writes independently playable files, stores SHA-256 checksums and atomic checkpoints, resumes verified segments, then stream-copy stitches compatible tracks. See VIDEO_EXPORT.md. The renderer reuses one bitmap, pixel array and YUV buffer and feeds one frame at a time.
