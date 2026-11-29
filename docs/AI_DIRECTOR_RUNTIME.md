# AI director runtime

## Current implementation

- `DirectorPlanModels.kt` contains the persistable production brief, bounded user key points, script, claim-level citation/review records, storyboard and proposed-action schema.
- `OpenAiCompatibleDirectorProvider.kt` implements an optional OpenAI Chat Completions-compatible HTTPS provider. Endpoint and model are configured in the AI Director dialog. The user explicitly starts generation; the brief is sent only to that endpoint. API keys are transient and are not persisted in project data or preferences.
- A model response is parsed as a structured `DirectorPlan`, then `DirectorPlanOrchestrator` binds the requested brief, limits payload sizes, validates the plan, and resets every model action to `PROPOSED` with user approval required.
- Generated narration and storyboard are aligned to editable scene IDs. Deterministic visual generation remains the fallback for timeline scene creation and offline operation.
- `DirectorPlanReview` validates bounded JSON-object action payloads, narration timing, storyboard shots, claim IDs, citation membership and review-state consistency.
- `DirectorToolRegistry` refuses to validate or execute unapproved actions and refuses unregistered action types. No production tools are registered or exposed in the UI yet.

## Research and claim review

- Key points supplied in the brief become individual `ResearchClaim` records.
- Source discovery from Wikipedia and OpenAlex produces source leads and beat-level relevance hints only.
- A reviewer must explicitly attach a source from the project's research library to a claim, open and inspect the original page, and mark it supported, contradicted or insufficient. A supported claim requires at least one explicit citation.
- The overall script status becomes REVIEWED only when every tracked claim is supported and cited; contradicted claims set NEEDS_REVISION.
- Model-generated factual assertions beyond user-supplied key points are not automatically extracted into claim records and must still be checked separately.

## Provider and privacy constraints

- Studio does not require a paid API and does not bundle a hosted inference endpoint. Users may configure any compatible provider they are entitled to use.
- Remote endpoints must use HTTPS. Redirects are not followed, response bodies are bounded, and the API key is not written to disk.
- Manual editing and deterministic generation remain available without a model provider.

## Remaining work

- Full source-page ingestion, exact page/section citation locators, and stronger claim-to-source evidence review.
- Automatic extraction of additional factual claims from model narration, without confusing explanatory prose with verifiable claims.
- A concrete allow-listed production tool set and UI for reviewing, approving, rejecting and executing action proposals.
- Provider integration, compilation, test and Android-device verification. Tests have been added but not run because the build billing restriction is active.
