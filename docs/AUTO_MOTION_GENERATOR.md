# Automatic Motion Graphics Generator

The editor's **Auto-generate Motion Graphics Video** action creates an editable multi-scene project from a topic, optional user-supplied key points, target duration, video format, and visual palette.

Formats: Explainer, Social Promo, Infographic, and Kinetic Type. Palettes: Midnight, Neon, Editorial, and Science. The Infographic format accepts up to eight user-entered `label,value` rows and turns them into animated bar charts.

## Current behavior

1. Enter a topic and optional key points; choose Explainer, Social Promo, Infographic or Kinetic Type and a palette.
2. For an Infographic, optionally enter up to eight `label,value` rows for animated bars.
3. Reuse relevant local CC0 images and optionally search online CC0 catalogues.
4. Generate the scene sequence, a draft narration script and linked storyboard; the editor opens at the first scene and lets you scrub or jump between scenes.
5. Adjust generated image-layer position, size, opacity and visibility.
6. Optionally open the MP4 save picker automatically. Projects over five minutes use resumable segmented rendering.

- Generates a title/opening scene, paced chapter scenes, and a closing takeaway scene.
- Converts each supplied key point into an animated typography-led visual card.
- Uses four palettes: Midnight, Neon, Editorial, and Science.
- First reuses relevant explicitly CC0-licensed images already in the local asset library; optionally searches Openverse, Art Institute of Chicago, The Met and Cleveland Museum of Art for additional CC0 images, imports selected results with provenance, and places them as animated image layers.
- Varies six composition patterns: focal rings, idea cards, node sequences, layered blocks, side-by-side comparisons and timelines.
- Adds animated chapter progress indicators, shapes, connected lines, accent blocks and fade-through-black transitions.
- Adds deterministic ambient particle accents, subtle camera push/pan keyframes, and staggered moving accent elements distributed across the full scene duration so longer scenes do not become static after their opening animation.
- Creates a vector layer and timeline clip for each scene; all generated shapes and text remain editable project data.
- Distributes the exact requested frame count across scenes, with no gaps or overlaps.
- Saves a structured storyboard for each generated scene in the project’s Director Plan so later script/research automation can build on it.
- Previews the complete master timeline scene by scene, with a scene-navigation strip for jumping between generated chapters.
- Exposes imported image layers in the editor with editable position, size, opacity and visibility controls.
- Can open the MP4 destination picker automatically after generation; projects longer than five minutes route to the resumable segmented renderer.
- Works locally and does not require an AI provider, API key, network access, or image-generation model.

## Accuracy and limitations

The template generator only uses the topic and key points supplied by the user. It creates a clearly marked, unreviewed narration draft from those inputs and marks factual research as required; it does not claim the draft is researched or fact-checked. If no key points are entered, it uses neutral structural prompts such as "The central question" and "What to remember". Online image search is optional and accepts only explicit CC0 results; if no relevant result is found, procedural graphics remain as the fallback. It does not fabricate facts, citations, narration, voice-over, statistics, or scientific claims.

This is a visual-first automatic project generator, not yet a complete autonomous topic-to-published-video system. Its motion choreography currently uses staggered procedural accent elements rather than a full beat-synchronized motion-design engine. Research-backed script generation, citation review, TTS narration, subtitles, richer data-driven charts, transition compositing, and full multi-track media composition remain separate work. A generated project is editable and can be previewed/exported through the supported procedural renderer; imported video/image timeline clips are not silently included by this generator.

## Device strategy

Scene generation is lightweight Kotlin data construction. Rendering remains frame-streamed through Android MediaCodec; no full-length frame bitmap or audio array is created. Long projects should use the segmented renderer and master-timeline audio path. Actual speed and thermal behavior still require testing on the CMF Phone 1.
