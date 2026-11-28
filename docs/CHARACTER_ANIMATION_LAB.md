# Character Animation Lab

## Implemented foundation

- Serializable per-scene 2D character rigs with named bones and parent-child hierarchy.
- Bone lengths, thickness, color and rest rotations.
- Per-bone rotation keyframes stored in project frames.
- Stateless interpolation with shortest-path angle blending.
- Canvas preview draws hierarchical bone segments and joints at the current playhead frame.
- Starter humanoid preset and one-tap arm-wave keyframe action.
- Hierarchy validation rejects duplicate IDs, missing parents, self-parenting and cycles.
- Older projects remain compatible because scene rig lists default to empty.

## Bone pose editor

- Select any bone in the active rig from a horizontally scrolling bone strip.
- Adjust the selected bone's local rotation with a -360° to +360° control.
- Commit the pose as a keyframe at the current timeline playhead.
- Set a rest-pose key at the playhead or remove the key at that exact frame.
- Key insertion replaces an existing key at the same frame and keeps all keys sorted.
- All pose commits use the project edit/history path, so undo/redo and autosave apply.

## Not yet implemented

This is still a skeletal authoring prototype, not a complete character-animation system. IK solvers, draggable bone handles, mesh/weighted skin deformation, sprite-part attachment, retargeting, walk/run cycle library, arbitrary creature templates, onion-skinning and export integration are future work. The current renderer draws a stick-rig visualization rather than deforming artwork.

## Design direction

Rigs are not restricted to the humanoid preset. The data model supports arbitrary named bone trees so future authoring tools can support animals, creatures and mechanical characters. The model is deterministic and offline-first.
