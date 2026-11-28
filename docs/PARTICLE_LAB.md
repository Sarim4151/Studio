# Particle Lab

Particle Lab is the first creative plugin implemented beyond the initial catalog.

## Current implementation

- Serializable per-scene particle emitter settings.
- Deterministic seeded particle motion; a fixed project frame and emitter configuration render identically.
- Emission rate, lifetime, velocity, direction/spread, gravity, size variation and color are configurable in the project model.
- Bounded Canvas rendering, capped at 2,000 live particles per emitter.
- The project editor can add a floating-particle preset to the active scene.
- Existing projects remain compatible because scene emitters default to an empty list.

## Current limitations

This is a first usable emitter foundation, not a full particle authoring panel. The initial UI adds a preset emitter; parameter editing, emitter transforms, GPU batching, collision fields, forces, trails, particle images and export integration remain future work. Preview performance has not yet been benchmarked on the target phone.

## Performance rules

Particle motion is sampled from project time rather than accumulated frame history. Rendering bounds particle counts and creates no per-particle bitmaps. Future GPU paths must retain a CPU fallback and respect device thermal and memory budgets.
