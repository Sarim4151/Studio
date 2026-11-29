# Automatic research discovery

Automatic production optionally discovers research leads through keyless Wikimedia Wikipedia and OpenAlex endpoints.

## Providers and retrieval

- Wikimedia Wikipedia Search API returns page titles and search snippets. A follow-up query retrieves a bounded plain-text lead extract for each selected page.
- OpenAlex Works API returns scholarly work titles, DOI or OpenAlex links, publication year, available author names and the abstract reconstructed from its inverted index.
- Each source stores its provider, source URL, metadata, bounded excerpt and retrieval timestamp. Per-provider/query failures and empty-result cases are returned as diagnostics and persisted in production research notes/audit information.
- At most three queries are issued per production request (topic plus up to two key points); results are deduplicated and limited to 12.
- Requests use HTTPS, fixed provider hosts, connection/read timeouts, response-size limits and no API key. Redirects are disabled. Provider failures are isolated and recorded as research limitations so the director workflow can continue with no sources.

## How results are used

- Beat-level source links use normalized title/snippet/excerpt token overlap. They are relevance hints only and never establish that a source supports a claim.
- User-supplied key points are stored as individual `ResearchClaim` records and linked to the closest matching narration beat where possible.
- A reviewer explicitly attaches a source lead to a claim, may enter a page/section/table/paragraph locator, opens the original source, records reviewer notes and marks the claim supported, contradicted or insufficient.
- A claim cannot be marked supported without at least one explicit citation. Overall status becomes `REVIEWED` only when every tracked claim is supported and cited; contradicted claims set `NEEDS_REVISION`.
- Source lead links and explicit claim citations are separate fields and are never automatically conflated.

## Important limitations

- Wikipedia extracts and OpenAlex abstracts are limited to 1,800 characters. Full article/paper text, figures, tables, supplements and source snapshots are not downloaded or archived.
- OpenAlex abstract availability depends on the provider's indexed record; many works have no abstract.
- Source overlap is not semantic entailment or fact-checking. No claim is automatically verified. The same strict HTTPS host/port/credential-query allow-list is applied before citations are attached or source links are opened.
- Only key points explicitly supplied by the user become claim records. Additional factual assertions in model-generated narration still require separate human review.
- Citation locators and reviewer notes are manually entered; the app does not automatically identify page numbers or relevant source passages.
