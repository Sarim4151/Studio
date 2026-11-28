# Video media pipeline

## Current implementation

The Android app now has a first real video-media path:

1. The editor opens Android's Storage Access Framework document picker filtered to `video/*`.
2. It requests a persistable read grant for the selected content URI.
3. It reads duration, encoded dimensions and rotation with MediaMetadataRetriever on an IO dispatcher, releasing the native retriever after use. Metadata extraction failures are non-fatal; unknown values remain null and the scene duration is used as a safe fallback.
4. It creates a VIDEO layer and VIDEO timeline track with a clip referencing that URI. The clip duration is derived from the source duration at the project's frame rate, rounded up so the final partial frame is retained; the first scene and project duration are extended when needed.
5. The clip stores its source URI, MIME type, duration, dimensions and rotation. These metadata fields are optional so older `.studio` files remain readable.
6. A pure timeline resolver identifies active video clips at a scene-local playhead frame, respecting clip bounds, source duration, clip/layer visibility, track mute, source-in frame and playback rate.
7. Each imported video clip has a Preview action that seeks its Media3 preview to the source position corresponding to the current playhead and applies the clip playback rate. The player is released when the dialog closes.

The preview is intentionally separate from the procedural composition Canvas. It does not yet composite video with graphics, effects, or other timeline tracks. Source metadata is now available for the upcoming timeline-aware playback and source-trimming work.

## Dependencies

- AndroidX Media3 ExoPlayer 1.11.1: media playback and decoding.
- AndroidX Media3 UI 1.11.1: PlayerView controls and video surface.

## Next integration stages

1. Replace the per-clip preview action with continuous timeline playback that advances the project playhead and switches sources at clip boundaries.
2. Add audio-track playback and synchronized preview.
3. Add Media3 Transformer export for supported trim, scale, rotate, overlay and filter operations.
4. Add a compositor path for multi-track graphics/video, then a segmented render coordinator and validated stitch/mux stage.

## Device constraints

The initial target is 720p preview and 1080p export at 24 fps on the CMF Phone 1. Resolution and frame rate must be benchmarked on-device before being promoted as guaranteed. Preview should use bounded buffers and release player/decoder resources promptly. Long exports must use resumable segments rather than retaining an entire video in memory.

## Honest capability boundary

Video import, project persistence and single-video playback preview are implemented. Timeline-synchronized multi-track playback, audio mixing, effects compositing and actual video export are not implemented by this milestone.


## Timeline playback update

The main scene preview now has a Play/Pause clock that advances the playhead at the project's frame rate and loops at the end. Vector elements, particles, skeletal poses, frame drawings, camera motion, and timed colour effects update from that playhead. This is **scene animation playback**, not yet synchronized multi-track video playback: imported video clips still open in their dedicated ExoPlayer preview, and audio mixing/video compositing/export remain unimplemented.
