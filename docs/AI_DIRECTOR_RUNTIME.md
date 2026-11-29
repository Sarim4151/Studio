# AI director runtime

## Connected generation

- `DirectorPlanModels.kt` contains the persistable production brief, bounded user key points, script, claim-level citation/review records, storyboard and typed action-proposal schema.
- `OpenAiCompatibleDirectorProvider.kt` implements an optional OpenAI Chat Completions-compatible HTTPS provider. Endpoint and model are configured in the AI Director dialog. Generation is explicit; the brief is sent only after the user selects Generate.
- API keys are entered transiently, are not saved in project data/preferences, and are rejected if they contain control characters or exceed the input bound. Endpoint URLs reject embedded credentials, obvious secret-bearing query parameters and fragments. Remote redirects are disabled. Response size, model name and endpoint length are bounded.
- A model response is parsed as a structured `DirectorPlan`. `DirectorPlanOrchestrator` binds the original user brief, limits output sizes, validates narration/storyboard/action data and resets every proposed action to `PROPOSED` with approval required.
- Model narration and storyboard scenes are aligned to editable timeline scene IDs. Storyboard titles and purposes direct the scene text; bounded visual-element cues select editable vector diagrams for branching paths, orbits, timelines, comparisons and charts, with a generic connected-node fallback. If the provider omits a script, the deterministic narration/storyboard fallback is used. Visual scene creation remains the deterministic app generator, not arbitrary model code.
- Deterministic generation remains available without a model provider.

## Research and claim review

- Key points supplied in the brief become individual `ResearchClaim` records and are linked to the closest matching narration beat when a non-zero text overlap exists. Narration beats are split at sentence boundaries into separate `NARRATION_BEAT` claim candidates; questions and short fragments are omitted, and candidates are capped to the plan limit.
- Wikipedia lead extracts (bounded to 1,800 characters) and OpenAlex abstracts (bounded to 1,800 characters) are retrieved with timestamps. Search responses are size-bounded, HTTPS-only, restricted to known provider hosts and do not follow redirects. Per-provider/query failures and empty-result cases are now recorded in the production research notes.
- Beat/source associations are relevance hints only. They are not citations and do not establish that a source supports a claim. The linking function independently filters to the trusted provider allow-list, even if a caller supplies arbitrary source records.
- The narration draft UI lets a reviewer attach a recognized trusted source from the project's research library, enter a page/section/table/paragraph locator, add reviewer notes, open the original source and mark a claim supported, contradicted or insufficient. Untrusted or credential-bearing URLs cannot be attached as citations or opened from this UI.
- A claim cannot be marked supported without an explicit citation. The overall script becomes `REVIEWED` only when every tracked claim is supported and cited; a contradicted claim sets `NEEDS_REVISION`.
- Source citations and beat-level relevance links are separate. Model-generated source records and claims are not trusted: generation replaces model research records with the app's discovered source set and creates claim candidates from both user-supplied key points and narration beats.
- Sentence splitting is a deterministic heuristic, not semantic claim extraction: common titles/abbreviations and decimal points are protected from false sentence boundaries, but compound clauses within one sentence may still contain multiple assertions, and unusual abbreviations or sentence fragments can be imperfectly classified. No candidate is automatically marked factual or verified.

## Action proposals and execution boundary

- Model actions are typed proposals with bounded JSON-object parameters and rationale. The orchestrator discards model-supplied approval/execution states and forces `PROPOSED` plus `requiresApproval=true`.
- The narration draft UI exposes Approve proposal and Reject controls. The UI explicitly says approval records the user's decision only; it does not execute an action.
- `DirectorToolRegistry` accepts only app-registered tools, refuses unapproved actions and validates before execution. No concrete production tools are currently registered, so proposals cannot perform project mutations.

## Provider and privacy constraints

- Studio does not require a paid API and does not bundle a hosted inference endpoint. Users may configure a compatible provider they are entitled to use. A free hosted endpoint is not guaranteed.
- Manual editing and deterministic generation remain available without a model provider.
- Compilation, test execution, provider integration and Android-device behaviour remain unverified while the build billing restriction is active. Regression tests have been added but not run. No new external library was justified for this phase: the existing Kotlin serialization, coroutine and HTTPS networking stack covers the implemented provider and source-review boundary.
