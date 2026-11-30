# 2D Animation Principles and KinetiFrame IK

Anticipation and Follow-Through: Before any major character jump, reach, or turn, insert 3 to 5 frames of opposite anticipation motion at 24 fps, then overshoot slightly and settle with ease-in-out timing instead of linear jumps.

Squash and Stretch Volume: Preserve volume during bounce, impact, and jump arcs by pairing vertical stretch with slight horizontal compression, keeping character proportions consistent across keyframes.

Arcs and Secondary Motion: Move hands, wings, tails, and heads along curved arcs rather than straight lines. Offset wing tips, hair, and secondary limbs by 2 to 4 frames behind the torso root motion for organic flow.

KinetiFrame TwoBoneIk and Fabrik: Use TwoBoneIk for 2-bone arms and legs with explicit bendSide so elbows and knees never flip mid-motion. Use Fabrik for 3+ bone spine, tail, or wing chains reaching dynamic targets.

ActorView 4-Way Staging: Switch Tavi ActorView between FRONT for direct hook delivery, THREE_QUARTER for natural explaining, PROFILE for walking across screen, and BACK for dramatic reveals or turning away.

RootMotion Presets at 24 fps: Use PRESENT_BOUNCE for upbeat host narration, WALK_ACROSS for transitions, WAVE_GREET for openings, JUMP_ARC for energetic emphasis, and HOVER_FLOAT for space, myth, or zero-gravity scenes.
