# Automatic online visual assets

The automatic motion-graphics workflow can search and download relevant image assets instead of relying only on assets already imported by the user.

## Sources

- Openverse
- Wikimedia Commons
- Art Institute of Chicago
- The Metropolitan Museum of Art
- Cleveland Museum of Art
- Pexels (official API; optional user API key)
- Pixabay (official API; optional user API key)

Pexels and Pixabay provide stock photos and video search. Still images can be selected by the automatic scene matcher. Video clips can be downloaded through the online asset browser and imported into the app's video asset workflow.

## Selection and licensing

- Automatic placement accepts recognized CC0/public-domain items, CC BY, CC BY-SA, and provider-specific Pexels/Pixabay content licence results.
- Non-commercial (NC), no-derivatives (ND), unknown and missing Creative Commons licences are excluded.
- Provider-specific content licences are not labelled as Creative Commons. Their restrictions and licence URLs are retained for review.
- Results are matched against each scene's visible title/headline; unrelated images are not inserted as filler.
- Up to six relevant images can be attached to a project.
- Downloads are stored in the app-private asset catalogue and de-duplicated by SHA-256.

## API keys

Pexels and Pixabay require their own API keys. Enter them in Online Asset Library → API keys. They are encrypted using AES-GCM with a non-exportable Android Keystore key and remain on the device. Keys are never embedded in source code. Pexels sends its key in the Authorization header; Pixabay's API requires its key as a query parameter.

Official portals:
- https://www.pexels.com/api/
- https://pixabay.com/api/docs/

## Provenance and review

Each imported record retains its provider, source page, creator, licence identifier and URL, attribution and restrictions. Review the source page and current licence before publishing. This metadata matching is not legal advice or automated rights clearance.

The workflow falls back to procedural visuals when no relevant reusable image is found. It does not scrape provider websites or bypass access controls.
