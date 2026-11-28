# Scene-aware visual asset placement

Automatic motion-graphics generation now ranks imported CC0 images against each generated scene instead of assigning images in a round-robin sequence.

- Candidate images must be image assets with an explicit CC0 licence.
- Matching uses words from the scene's visible text and title.
- The scene's main headline receives extra weight, so a repeated topic footer does not dominate the subject match.
- Images with no meaningful overlap are not inserted as decorative filler.
- Existing provenance and local asset paths are retained.

This is a lightweight lexical relevance baseline, not semantic vision. It does not inspect image pixels or guarantee that a matching title accurately describes the image. The user can still replace or remove the selected image in the editor.
