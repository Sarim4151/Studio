# Audio Workbench

## Implemented foundations

- Import audio from Android document providers with a persistable read grant.
- Read source duration with `MediaMetadataRetriever` on an IO dispatcher. If a provider cannot expose duration, import remains possible and uses the scene-duration fallback.
- Audio clips are placed on their own timeline track and extend the scene/project duration when their known source duration is longer.
- Per-clip mix settings are persisted in the project: linear volume (0–200%), constant-power stereo pan (-100% left to +100% right), mute, fade-in and fade-out frame counts.
- Each imported audio clip can be auditioned in an ExoPlayer dialog, seeking to the clip's resolved source position at the current timeline playhead and respecting its playback-rate setting.
- Timeline controls edit volume, pan, mute, playback speed (0.5×–2×) and adjustable fade-in/fade-out durations (up to ten seconds or the clip length). Edits participate in undo/redo and autosave.
- `AudioMixEngine` is a deterministic, pure Kotlin stereo PCM mixer. It mixes decoded interleaved stereo buffers at the master sample rate, aligns clips by timeline frame, supports source-in sample offsets, applies per-clip gain/pan/fades and track/clip mute, reports pre-limiter peak, and optionally applies a hard sample ceiling. Long-form work uses `mixChunk` in bounded blocks of at most ten seconds; the convenience whole-buffer helper is capped at 30 seconds to prevent accidental master-length allocations. PcmClip also supports a windowed source PCM block with a global source-sample offset, so a future file-backed reader can load only the samples needed for each render chunk.
- `AudioPcmDecoder` streams document-provider audio through Android `MediaExtractor` + `MediaCodec`, releases native resources in `finally`, checks cancellation, and delivers bounded Float PCM chunks instead of allocating a whole-track buffer.
- `PcmFormatConverter` provides mono/stereo/multichannel-to-stereo conversion and linear sample-rate conversion for decoded PCM blocks.
- `AudioLoudnessProcessor` measures RMS dBFS and can normalize toward a target RMS level subject to a sample-peak ceiling. It explicitly does **not** claim EBU R128 integrated LUFS compliance.
- `SidechainDucker` applies attack/release-smoothed ducking to a stereo bed from a mono or multichannel voice side-chain.
- The PCM mix core is independent of Android decoding/encoding, making its behavior testable without media hardware.

## Important current limits

The audition dialog plays one selected source clip; it is not yet a synchronized multi-track timeline monitor. AacAudioExporter now encodes the file-backed master timeline in bounded PCM chunks to stereo AAC-LC (48 kHz, 192 kbps target), and Mp4AudioMuxer combines that audio track with the stitched video without re-encoding. SegmentedRenderCoordinator invokes this after all video sections complete, preserving one continuous soundtrack across the master timeline.

This is not yet a complete audio export pipeline. The application currently imports audio and stores editable mix settings, but it does not yet play all timeline audio tracks in sync during preview, perform stateful high-quality sample-rate conversion across decoder chunk boundaries, integrate EBU R128/ITU loudness measurement and normalization, or apply side-chain ducking automatically during export.

The `targetLufs` and `duckingGroup` model fields are metadata only at this stage; no loudness normalizer or side-chain compressor is claimed. The PCM mixer expects stereo buffers already decoded and resampled to the requested output sample rate. Its limiter is a safety ceiling, not a mastering limiter.

## Next integration steps

1. Wire AudioPcmFileStore and AudioTimelineMixer into the project-level audio render/export pipeline, with cache invalidation keyed by source URI and file metadata.
2. Add timeline-synchronous multi-track preview and robust resampler state across chunk boundaries.
3. Replace the current RMS-only loudness helper with a verified K-weighted EBU R128 integrated loudness meter and gating/true-peak limiter if broadcast-grade loudness is required; the current RMS helper and side-chain ducking foundation are not a substitute.
4. Feed mixed PCM into the segmented render/export pipeline and mux it with video while preserving a single global soundtrack timeline across segments.
5. Validate A/V sync, peak levels, fades and segment seams on-device.

## Resource safeguards

- Keep decode and mix buffers bounded; the mixer accepts at most ten seconds per chunk and callers must write/release each block before requesting the next. Never allocate a whole-song PCM array for long-form productions.
- Run decoding/mixing off the main thread.
- Respect Android document-provider permissions and release every extractor/codec on success, cancellation or failure.
- Do not silently substitute missing or unsupported audio. Report the source and the fallback to the user.
