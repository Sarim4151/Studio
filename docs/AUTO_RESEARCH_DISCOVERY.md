# Automatic research discovery

Automatic motion-graphics generation now performs optional keyless source discovery for the topic and up to two supplied key points.

## Providers

- Wikimedia Wikipedia Search API: encyclopedic background and page snippets.
- OpenAlex Works API: scholarly work titles, DOI links, publication years and available author names.

Requests use HTTPS, bounded response sizes, connection/read timeouts and no API key. Provider failures are isolated so offline or unavailable research services do not prevent project generation.

## How results are used

- Up to 12 deduplicated source leads are stored in the project's production script.
- The narration review displays provider, title, snippet and a link to the source.
- Finding source leads changes the script status to IN_PROGRESS, not REVIEWED.
- The user must compare every factual claim with the original source and revise the narration before publication.

This is research discovery, not automated fact verification. Wikipedia snippets and scholarly search metadata are leads; the app does not infer that a source supports a claim merely because its title matched the search.
