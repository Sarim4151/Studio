# Device-aware adaptive rendering

## Runtime inventory
Studio inspects Android build/ABI data, CPU core count, total and available system memory, app heap ceiling, free app-volume storage, display modes/refresh rates, OpenGL ES version, battery temperature, Android thermal status/headroom, and Android-advertised H.264/HEVC/VP9/AV1 encoder and decoder capabilities.

Codec capability maxima are informational. Export selection separately checks the requested dimensions and frame rate and requires a compatible YUV420 input format.

## Opt-in workload benchmark
The Device & rendering profile screen offers a short, user-initiated benchmark. It:
1. Renders a bounded synthetic scene using Studio's actual ProceduralGraphicRenderer at 640×360.
2. Measures ARGB-to-YUV420 conversion throughput.
3. Encodes a short H.264 sample using an advertised compatible MediaCodec encoder, preferring hardware acceleration.
4. Muxes the sample to a temporary cache MP4, then measures MediaMetadataRetriever scaled-frame decoding.
5. Recycles bitmaps, releases codecs/retrievers/muxers and deletes the temporary sample.

The benchmark is deliberately short and bounded. It is not a sustained 1080p export test, and results can vary with background load, thermal state, firmware codec implementation and battery/power mode. It stops or skips codec work when Android reports severe thermal status. Results are stored only in app-private preferences.

## Adaptive policy
The policy is recalculated from available memory, Android low-memory state, thermal status and the most recent benchmark:
- Conservative: 960px preview long-edge recommendation, 24 FPS playback cap, one retained video retriever, 3-minute new render segments.
- Balanced: 1280px preview recommendation, 30 FPS playback cap, one retained video retriever, 5-minute new render segments.
- Performance: 1600px preview recommendation, 30 FPS playback cap, up to two retained video retrievers, 5-minute new render segments.

The performance tier requires at least 2.5 GiB available memory, a completed healthy benchmark and no moderate-or-higher thermal status. Low memory, Android low-memory state, severe thermal status, a thermally interrupted benchmark, or a slow measured pipeline selects Conservative.

Preview playback cadence is applied in the editor and refreshed while playing. The composition is rendered into a reusable app-owned offscreen bitmap capped by the active profile's long-edge budget, then scaled to the viewport; the bitmap is reused across frames and recycled when the project editor leaves composition.

## Export safeguards
- H.264 encoder selection prefers an Android-advertised hardware encoder, but only if it supports the project's requested dimensions, frame rate and a supported YUV420 input path. Compatible software encoders remain fallback candidates.
- Video retriever cache size follows the adaptive decoder budget and is capped at two. Low-memory profiles retain one.
- Video export checks system memory at least once per second. It aborts a segment safely if Android reports low memory or available memory falls below 512 MiB.
- Long-form AAC mixing applies the same 512 MiB/low-memory guard and severe-thermal recovery wait at one-second timeline intervals.
- Severe thermal status triggers short waits for recovery, up to 60 seconds. If the device does not recover, export stops with a retryable error; the segmented coordinator preserves completed checkpoints.
- New segmented plans are capped by the current profile. Existing structurally valid checkpoint plans are preserved to avoid invalidating completed segments.

## Known limitations
- The generated decoder sample is synthetic 640×360 H.264; it does not validate every imported codec profile, resolution, frame rate, rotation or container.
- Multiple simultaneous footage clips are decoded sequentially, and a one-retriever cache can cause repeated source reopen overhead when clips overlap.
- The offscreen preview is a software Bitmap Canvas path; it reduces raster dimensions and pixel memory but does not benchmark or exploit the GPU preview path directly.
- No build, unit test, instrumentation test or device export has been run while the GitHub Actions billing restriction is active. Source changes and test additions must be treated as unverified until a build and on-device run are permitted.
