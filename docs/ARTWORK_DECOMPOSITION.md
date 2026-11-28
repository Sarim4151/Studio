# Artwork Decomposition

## Current implementation

The Character Animation Lab can turn an imported still image into multiple independently editable character parts:

1. Import a PNG, JPEG, or other image supported by Android's bitmap decoder into the app-private Asset Library.
2. Open **Decompose artwork** while a character rig is active.
3. Tap around one visible part to trace a polygon. The editor stores normalized source-image coordinates.
4. Name the part and attach it to an existing rig bone.
5. The polygon is triangulated with ear clipping (including concave simple polygons), converted to a textured mesh, and added to the rig.
6. Repeat for other parts. Mesh z-order controls draw order.

The renderer maps each mesh triangle's source UV coordinates onto the current skinned vertex positions. It loads source textures lazily from the app-private asset directory, downsamples decoded textures to a maximum 2048-pixel edge, and keeps a bounded 16 MiB bitmap cache. Missing textures fall back to the mesh's solid color instead of crashing the preview.

Project data retains the source asset ID, relative texture path, polygon, bone assignment, mesh ID, and z-order. Mesh and part records are serialized with the project; older project files receive empty artwork-part lists and default mesh texture fields.

## Boundaries

- This first decomposition path is **manual polygon tracing**, not automatic semantic segmentation.
- The extracted part contains only pixels visible inside the traced polygon. It does not invent hidden pixels or inpaint holes revealed when a limb moves.
- Each new part starts fully weighted to the selected bone. Use the mesh weight editor and later generalized rigging tools to refine deformation.
- Current lasso input is point-based polygon tracing; it is not a freehand brush mask.
- Device performance and texture quality still require testing on the CMF Phone 1.

## Planned extension

The next increment adds optional on-device interactive segmentation so a user can seed an object with positive/negative points and refine the mask, while retaining manual polygon tracing as the offline fallback. The model will be downloaded on demand, checksum-verified, and kept out of the base APK.
