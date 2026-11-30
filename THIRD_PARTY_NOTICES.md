# Third-Party Notices

This project incorporates modular components from the following open-source projects:

## KinetiFrame
- **Source**: https://github.com/DonnC/kinetiframe (branch `develop`)
- **License**: Apache License, Version 2.0 (`LICENSES/KinetiFrame-Apache-2.0.txt`)
- **Attribution / Notice**: `LICENSES/KinetiFrame-NOTICE.txt`
- **Integrated Module**: `modules/kinetiframe-engine` (`:kinetiframe-engine`)
- **Included Components**:
  - `Point2` (`core/geometry`)
  - `ActorView` (`core/actor/rigging`)
  - `PerformancePlayback`, `CurveInterpolation`, `PerformanceTiming`, `PresetClockMode`, `PresetTiming` (`core/actor/motion`)
  - `SkinAffine`, `SkinMesh`, `ArtworkSkin` + serializers (`core/actor/artwork`)
  - `Fabrik` multi-bone inverse kinematics (`engine/math`)
  - `TwoBoneIk`, `BendLimits`, `SkinDeformation` dual-quaternion mesh skinning (`engine/rigging/math`)
  - `PerformanceClock` (`engine/rigging/motion`)
