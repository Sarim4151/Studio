# Scene-aware visual asset placement

Automatic motion-graphics generation ranks imported and newly downloaded image assets against each generated scene instead of assigning images in a round-robin sequence.

- Candidate images include recognized CC0/public-domain works, CC BY and CC BY-SA items, and images supplied under the Pexels or Pixabay content licences.
- Pexels and Pixabay candidates are searched only when the user has configured the corresponding API key in Online Asset Library → API keys.
- Matching uses words from the scene's visible text and title. The scene's main headline receives extra weight.
- Images with no meaningful overlap are not inserted as decorative filler.
- Up to six selected images can be attached to a generated project.
- Existing provenance, attribution, licence URL and local asset paths are retained.

This is a lexical relevance baseline, not semantic vision. It does not inspect image pixels or guarantee that a matching title accurately describes the image. Provider content licences are not CC0; review each source's current terms and third-party rights before publishing. The user can replace or remove selected images in the editor.

Stock video results are searchable and downloadable through the online asset browser, but are not automatically attached as scene images. They remain video source assets for the editor's video workflow.
