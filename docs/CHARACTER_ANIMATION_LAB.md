# Character Animation Lab

## Implemented foundation

- Serializable per-scene 2D character rigs with named bones and parent-child hierarchy.
- Bone lengths, thickness, color and rest rotations.
- Per-bone rotation keyframes stored in project frames.
- Stateless interpolation with shortest-path angle blending.
- Canvas preview draws hierarchical bone segments and joints at the current playhead frame.
- Starter humanoid preset and a one-tap arm-wave keyframe action.
- Hierarchy validation rejects duplicate IDs, missing parents, self-parenting and cycles.
- Older projects remain compatible because scene rig lists default to empty.

## Not yet implemented

This is a skeletal prototype, not a complete character-animation system. IK solvers, editable bone handles, mesh/weighted skin deformation, sprite-part attachment, retargeting, walk/run cycle library, arbitrary creature templates, onion-skinning and export integration are future work. The current renderer draws a stick-rig visualization rather than deforming artwork.

## Design direction

Rigs are not restricted to the humanoid preset. The data model supports arbitrary named bone trees so future authoring tools can support animals, creatures and mechanical characters. The model is deterministic and offline-first.
