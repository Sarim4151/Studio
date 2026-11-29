# Automatic research discovery

Automatic production can optionally discover source leads using keyless Wikipedia and OpenAlex endpoints.

## Providers

- Wikimedia Wikipedia Search API: encyclopedic page titles and search snippets.
- OpenAlex Works API: scholarly work titles, DOI links, publication years and available author names.

Requests use HTTPS, bounded response sizes, connection/read timeouts and no API key. Provider failures are isolated so generation can continue offline. Results are deduplicated and limited to a small set.

## How results are used

- Up to 12 source leads are stored in the project's production script.
- Beat-level links use normalized, stop-word-filtered title/snippet overlap. They are relevance hints only and never establish that a source supports a claim.
- User-supplied key points are stored as individual `ResearchClaim` records. A reviewer explicitly attaches a source lead to a claim, opens the original page, inspects it, and marks the claim supported, contradicted or insufficient.
- A claim cannot be marked supported without at least one explicit citation. Overall status becomes REVIEWED only when every tracked claim is supported and cited; contradicted claims set NEEDS_REVISION.
- Source lead links and explicit claim citations are separate fields and are never automatically conflated.

## Important limitations

- Only bounded Wikipedia lead extracts (up to 1,800 characters) and OpenAlex abstracts (up to 1,800 characters) are ingested and timestamped. Full article/paper content is not downloaded or archived.
- Claim citations currently point to a source URL. Exact page/section/table locators are supported by the data model but not yet editable in the UI.
- Only key points explicitly supplied by the user are tracked as claims. Additional factual assertions in model-generated narration must still be reviewed separately.
- No claim is automatically fact-checked. A human must compare the claim with the original source and make the review decision.
