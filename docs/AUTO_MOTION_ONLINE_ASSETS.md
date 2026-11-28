# Automatic online visual assets

The automatic motion-graphics workflow can search and download matching images instead of relying only on assets already imported by the user.

## Sources and selection

- Searches Openverse, Wikimedia Commons, Art Institute of Chicago, The Metropolitan Museum of Art and Cleveland Museum of Art.
- Only records with a recognized reuse/adaptation licence are automatically imported: CC0, public-domain marks, CC BY and CC BY-SA.
- Non-commercial (NC), no-derivatives (ND), unknown and missing licences are excluded from automatic placement.
- Results are matched against each generated scene's visible title/headline; unrelated images are not inserted as filler.
- Up to six downloaded/local images can be attached to a project. Downloads are stored in the app-private asset catalogue and de-duplicated by SHA-256.

## Provenance and review

Each imported record retains its provider, source page, creator, licence identifier and URL, attribution and restrictions. CC BY and CC BY-SA require attribution; BY-SA may impose share-alike obligations on adaptations. The app does not claim that every item is cleared for every commercial or editorial use. Review the source page and licence before publishing.

NASA and Library of Congress results are not included in this automatic reuse path because their item-specific media/rights terms need additional review. They remain available through the broader asset browser. The workflow falls back to procedural visuals when no relevant reusable image is found.

This is metadata-based matching, not visual semantic verification. A title match does not prove that an image depicts the intended subject.
