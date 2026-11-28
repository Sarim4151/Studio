# Frame-by-frame drawing

The editor now has a persistent vector frame-drawing track.

## Current workflow

1. Add a **Drawing track** in the Frame-by-Frame Drawing panel.
2. Move the playhead to the frame to draw.
3. Tap **Draw frame** and draw strokes on the canvas.
4. Choose a palette colour and brush width, then save the frame.
5. Use **Duplicate previous** to create a new drawing from an earlier frame, or **Blank frame** to start clean.
6. Set the exposure duration on the drawing dialog. The saved drawing is held for that many frames.
7. Toggle onion skin to show the nearest previous and next drawings while editing and in the preview.

Drawings are stored as normalized vector points, colour, width, opacity, and frame exposure. They are part of the `.studio` project and render in the live preview. Duplicate creates new frame and stroke IDs so later edits do not alias the source frame.

## Temporal consistency contract

Each drawing track stores a style ID, palette, identity-reference asset IDs, and deterministic seed. `FrameDrawingAssistant` defines an optional provider contract with:
- prompt and target frame
- style and palette
- identity-reference asset IDs
- nearest previous and next drawing frames
- deterministic seed

A provider response must match the requested frame and retain prompt plus provider/model provenance. The app does not silently fabricate generated artwork.

## Honest capability boundary

- Manual vector drawing, exposure holds, duplicate-frame workflow, onion-skin preview, persistence, and rendering are implemented.
- **No AI drawing provider is connected yet.** The provider interface is a contract only; it does not generate images or call a paid service.
- Current drawing tools are a basic round vector brush and palette. Pressure sensitivity, fills, eraser/compositing modes, raster painting, pose-conditioned model inference, and temporal model evaluation remain future work.
- The renderer uses normalized stroke paths; it is not yet a full animation cel editor with per-layer blend modes.

