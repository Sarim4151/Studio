# Character Animation Lab

## Implemented
- Serializable hierarchical 2D rigs, bone dimensions/colors/rest angles and timeline keyframes.
- Bone selector, rotation control, key-at-playhead, rest key and remove-key actions; edits use history and autosave.
- Stateless shortest-path angle interpolation, humanoid starter rig and arm-wave example.
- Optional two-bone IK constraints link a root bone to its direct child and store a normalized target point.
- Analytic law-of-cosines solver computes both local rotations and supports mirrored bend direction.
- Canvas preview displays the IK target marker and clamps unreachable targets to the nearest reachable distance.

## Remaining
This is still a stick-rig prototype. Canvas dragging, mesh/weighted skin deformation, sprite-part attachment, retargeting, walk/run cycles, arbitrary creature templates, onion-skinning and export integration are not implemented yet.
