# Artwork Decomposition

## Current implementation

The Character Animation Lab can turn an imported still image into multiple independently editable character parts:

1. Import a PNG, JPEG, or other image supported by Android's bitmap decoder into the app-private Asset Library.
2. Open **Decompose artwork** while a character rig is active.
3. Choose **Trace polygon** and tap around a visible part, or choose **Magic select** and tap inside a flat-colour region. The editor stores normalized source-image coordinates.
4. Name the part and attach it to an existing rig bone.
5. The polygon is triangulated with ear clipping (including concave simple polygons), converted to a textured mesh, and added to the rig.
6. Repeat for other parts. Mesh z-order controls draw order.

The renderer maps each mesh triangle's source UV coordinates onto the current skinned vertex positions. It loads source textures lazily from the app-private asset directory, downsamples decoded textures to a maximum 2048-pixel edge, and keeps a bounded 16 MiB bitmap cache. Missing textures fall back to the mesh's solid color instead of crashing the preview.

Project data retains the source asset ID, relative texture path, polygon, bone assignment, mesh ID, and z-order. Mesh and part records are serialized with the project; older project files receive empty artwork-part lists and default mesh texture fields.

## Boundaries

- Magic select is an offline, seed-based RGB flood fill. It follows only the connected component around the tapped pixel, traces its outer contour, and exposes a colour-tolerance slider. It is deterministic and useful for flat-colour art, but it is **not semantic AI segmentation** and may leak across similar connected colours.
- Manual polygon tracing remains the reliable fallback for gradients, textured artwork, overlapping subjects, or poor colour boundaries.
- The extracted part contains only pixels visible inside the traced polygon. It does not invent hidden pixels or inpaint holes revealed when a limb moves.
- Each new part starts fully weighted to the selected bone. Use the mesh weight editor and later generalized rigging tools to refine deformation.
- Manual tracing is point-based polygon input, not a freehand brush mask. Magic select downsamples the working image to at most 512 px on its longest edge and limits the selected component to protect memory.
- Device performance and texture quality still require testing on the CMF Phone 1.

## Planned extension

The next increment should add an optional general-purpose on-device segmentation model with positive/negative refinement points. It must support more than human-only subjects, be downloaded on demand with checksum verification, and remain optional; manual tracing and colour-region selection stay available offline.
