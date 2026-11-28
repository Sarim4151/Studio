# Automatic free stock footage placement

When online assets are enabled during automatic motion-graphics generation, the studio searches configured official Pexels and Pixabay APIs for video results using the topic and key points.

- Only provider-returned MP4 video results are considered.
- Automatic import accepts only Pexels/Pixabay provider content-licence identifiers and HTTPS download URLs.
- Downloads are bounded to 80 MB, checked for MP4 container signature, and stored in the app-private asset library.
- Creator, source page, provider licence URL, attribution and restrictions are retained.
- Matching uses the generated scene title and visible headline. A clip is placed only when its title shares relevant terms with a scene; no unrelated filler footage is inserted.
- Each downloaded clip is assigned to at most one scene and becomes an editable VIDEO track clip.
- If an API key is missing, the provider returns no relevant free footage, or a download fails validation, the scene remains procedural rather than using a paid or unknown-licence substitute.

Pexels and Pixabay content licences are not CC0. Free access does not mean unrestricted redistribution; review the saved source and current provider terms before publication. This phase creates timeline media clips; it does not claim that full multi-track video compositing/export is complete.
