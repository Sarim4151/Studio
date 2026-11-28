# Visual compositor foundation

## Implemented

- Scene camera keyframes for normalized pan, zoom, and rotation, sampled with linear interpolation and shortest-path angular interpolation.
- Timed scene colour effects: grayscale, sepia, invert, brightness, and contrast. Effects are composited as a colour-filter layer over the scene.
- Existing vector shapes, text, particles, character rigs, weighted meshes, and frame-drawing tracks render under the same camera transform.
- Effect and camera data persist in `.studio` projects. Legacy scenes default to an identity camera and no effects.

## Current limits

- Camera controls currently write keyframes at the playhead; direct drag handles and Bézier camera easing are not implemented.
- Effects are global scene colour filters. There are no per-layer blend modes, masks, blur/glow kernels, depth effects, or shader graph yet.
- Scene transitions between separate scenes are not implemented.
- The renderer remains a live-preview renderer; this is not yet the final MediaCodec export path.
