# Studio plugin system

## Goal

Studio uses a capability-oriented plugin catalog so specialised tools can be added without
coupling the editor, timeline, renderer, asset browser and export pipeline. It is designed
for Android, offline-first operation and constrained devices such as the CMF Phone 1.

## Security model

- Executable plugins are trusted modules compiled into the application and registered by code.
- A remote catalog may provide metadata and downloadable assets, but a manifest alone can
  never execute DEX, APK, native libraries, JavaScript or other downloaded code.
- Future extension packages must use a versioned declarative format and Studio-owned,
  allowlisted operations. Permissions and resource limits are checked before use.
- Each plugin declares capabilities, maturity and offline support.
- Third-party source must pass licence, dependency, build and device-performance audits.
  Required licence notices and source provenance are retained.

## Initial catalog

| Plugin | Current state | Purpose |
|---|---|---|
| Asset Source Hub | Integrated | Existing multi-provider asset discovery and attributed imports |
| Procedural Graphics | Integrated | Existing vector/text graphics and procedural preview |
| Timeline Toolkit | Integrated | Existing tracks, clips, keyframes and immutable edit operations |
| Particle Lab | Integrated foundation | Deterministic seeded particle emitters in scene preview; advanced authoring and export pending |
| Character Animation | Integrated foundation | Editable bone hierarchy, keyframed joint rotation and humanoid starter rig; IK and skin deformation pending |
| Camera Motion | Planned | 2D/3D camera animation and shot presets |
| 3D Workbench | Planned | 3D models, materials, lighting and cameras |
| Audio Workbench | Planned | Mixing, waveform tools, cleanup and synchronization |
| AI Production Assistant | Planned | Optional local/remote script, storyboard, tagging and pose tools |

Integrated means the relevant foundation already exists in Studio; it does not mean the
catalog entry is a separate installable module or that every advanced feature is complete.
Planned entries are catalog declarations only and must not be presented as working tools. Character Animation currently provides a first skeletal-rig foundation; inverse kinematics, mesh skinning and full rig authoring remain future work. Particle Lab is an integrated first emitter foundation, not a complete particle suite.

## Android implementation sequence

1. Keep the registry and capability contracts independent of Compose UI.
2. Add a plugin browser with category filters, status, permissions, dependencies and licence details.
3. Integrate one capability at a time through stable Studio interfaces.
4. Add optional modules only after checking Android API compatibility, APK size, cold-start
   cost, peak memory, thermal behavior and sustained frame rate.
5. Keep essential editing, preview and export paths usable without network access.

## Device constraints

- Do not load all plugin assets or native engines at startup.
- Load plugin resources lazily and release GPU/native resources when a tool closes.
- Use bounded caches, proxies and cancellable background work.
- A plugin must declare offline behavior and estimated resource requirements.
- 3D, AI and high-cost effects remain optional and benchmark-gated on the target device.
