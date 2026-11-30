# Rigging, Skinning, and 4-View Transitions

Dual-Quaternion Skin Weight Blending: Keep joint vertex weights split smoothly (such as 50/50 at elbows and knees) so KinetiFrame SkinDeformation preserves sleeve and limb volume without pinching.

Multi-Bone Fabrik Follow-Through: Use Fabrik chains of 3 or more bones for tails, capes, tentacles, and feathered wings so tips lag naturally behind root body motion.

Seamless 4-View Turnarounds: Bridge FRONT to THREE_QUARTER to PROFILE to BACK ActorView switches over a quick 3-frame anticipation dip or blink so view changes feel intentional.

IK Reach Clamping: Keep TwoBoneIk targets within 90 percent of maximum limb length during normal acting to avoid straight-arm popping.
