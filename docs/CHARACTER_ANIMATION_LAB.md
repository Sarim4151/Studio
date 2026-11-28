# Character Animation Lab

## Implemented
- Serializable hierarchical 2D rigs, bone dimensions/colors/rest angles and timeline keyframes.
- Bone selector, rotation control, key-at-playhead, rest key and remove-key actions; edits use history and autosave.
- Stateless shortest-path angle interpolation, humanoid starter rig and arm-wave example.
- Optional two-bone IK constraints link a root bone to its direct child and store a normalized target point.
- Analytic law-of-cosines solver computes both local rotations and supports mirrored bend direction.
- Canvas preview displays the IK target marker and clamps unreachable targets to the nearest reachable distance.
- Serializable triangle meshes store normalized bind-pose vertices and up to four per-vertex bone influences.
- CPU linear-blend skinning maps each weighted vertex from bind transforms into the sampled animated pose, including IK.
- The starter humanoid can add/remove a two-bone right-arm polygon skin; its elbow vertices blend upper-arm and forearm weights.

## Remaining
The mesh system is an initial skinning foundation, not yet a complete character-art import workflow. Arbitrary mesh authoring, an interactive vertex/weight painter, image-to-mesh decomposition, sprite-part attachment, retargeting, walk/run cycles, arbitrary creature templates, onion-skinning and export integration remain future work.


## Mesh & Weight Editor foundation

The first editable-mesh operations are implemented as immutable, testable transformations:
- move a bind-pose vertex within normalized composition bounds;
- add vertices with one to four unique bone influences;
- remove vertices while dropping affected triangles and remapping surviving indices;
- replace or adjust a vertex's influences with normalized weights.

Every resulting mesh is revalidated by the serializable model. The editor operations do not yet provide a canvas UI, weight painting, automatic mesh generation, or arbitrary image decomposition; those are separate implementation steps in this phase.


### Mesh editing controls (first UI pass)

The editor now exposes vertex selection, bind-pose X/Y adjustment, vertex addition/removal, bone selection and per-vertex influence-weight adjustment. All edits pass through the project's immutable edit/update path, so they participate in undo/redo and autosave. Weight edits retain the model's maximum-four-influences and normalized-weight rules. This is a functional control panel; direct canvas vertex dragging, triangle creation/re-topology tools, brush-based weight painting and arbitrary imported-art mesh generation remain outstanding.


### Mesh editing controls

The Character Animation Lab includes bind-pose vertex selection and direct canvas dragging, numeric position controls, vertex add/remove, triangle creation/removal, per-vertex influence adjustment, and a radial weight-paint operation with distance falloff. Topology and weight edits are immutable project edits and therefore participate in undo/redo and autosave. The current editor exposes the starter right-arm mesh as the first editable mesh; generalized mesh selection and full artwork decomposition remain later work.

### Artwork decomposition and textured meshes

The editor now supports manual polygon tracing from imported images. Each traced part stores its source asset ID, normalized polygon, assigned bone, z-order, and linked mesh ID. Concave polygons are triangulated using ear clipping. The renderer maps source-image UVs onto the skinned triangle mesh and uses a bounded app-private texture cache. See `docs/ARTWORK_DECOMPOSITION.md` for the workflow and limitations.


## Multi-species roles and locomotion presets

`RigBone` now carries an optional serializable `RigBoneRole`. Existing projects decode missing roles as `OTHER`, so legacy rigs remain compatible. Roles can be assigned to selected bones in the Character Pose panel.

Built-in starter rigs now include:
- Humanoid: torso/head, paired arms and legs.
- Quadruped: body/head, front and hind limb chains, and tail.
- Bird: body/head, paired wings and legs.

The Walk, Run and Flap controls insert editable rotation keyframes at the playhead. The generator uses role-specific phase offsets (including diagonal quadruped gait and counter-swinging human arms), preserves keys outside the generated time range, and leaves untagged bones untouched. It currently writes two 24-frame cycles; it does not yet create a reusable non-destructive motion clip or automatically adapt stride to arbitrary creature proportions.

## Artwork selection update

Artwork decomposition now includes an offline Magic Select assist. It flood-fills the colour-connected component around a tapped seed, traces its outer contour, and allows tolerance adjustment. It is useful for flat-colour illustrations but is not semantic AI segmentation; manual polygon tracing remains the fallback for textured, overlapping, or low-contrast art.


Custom rig editing now supports selecting among multiple rigs, adding child bones, assigning semantic motion roles, adjusting bind-pose length/angle, and deleting leaf bones. Parent bones with children are protected from accidental deletion. When a leaf bone is removed, mesh influences and artwork-part assignments are rebound to a surviving bone, and IK constraints referencing the removed bone are dropped. This is still a 2D skeletal/mesh foundation; it does not automatically infer a rig from arbitrary imported artwork.
