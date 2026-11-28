# Video media pipeline

## Current implementation

The Android app now has a first real video-media path:

1. The editor opens Android's Storage Access Framework document picker filtered to `video/*`.
2. It requests a persistable read grant for the selected content URI.
3. It creates a VIDEO layer and VIDEO timeline track with a clip referencing that URI.
4. The clip stores its source URI and MIME type in the project model. These fields are optional so older `.studio` files remain readable.
5. A Media3 ExoPlayer preview dialog plays the selected source using Android's media playback stack and releases the player when the dialog closes.

The preview is intentionally separate from the procedural composition Canvas. It does not yet composite video with graphics, effects, or other timeline tracks.

## Dependencies

- AndroidX Media3 ExoPlayer 1.11.1: media playback and decoding.
- AndroidX Media3 UI 1.11.1: PlayerView controls and video surface.

## Next integration stages

1. Replace the temporary single-source preview with a timeline-aware playback controller.
2. Resolve clip source-in, playback rate, visibility, opacity, track mute and clip placement at the project playhead.
3. Add audio-track playback and synchronized preview.
4. Add Media3 Transformer export for supported trim, scale, rotate, overlay and filter operations.
5. Add a compositor path for multi-track graphics/video, then a segmented render coordinator and validated stitch/mux stage.

## Device constraints

The initial target is 720p preview and 1080p export at 24 fps on the CMF Phone 1. Resolution and frame rate must be benchmarked on-device before being promoted as guaranteed. Preview should use bounded buffers and release player/decoder resources promptly. Long exports must use resumable segments rather than retaining an entire video in memory.

## Honest capability boundary

Video import, project persistence and single-video playback preview are implemented. Timeline-synchronized multi-track playback, audio mixing, effects compositing and actual video export are not implemented by this milestone.
