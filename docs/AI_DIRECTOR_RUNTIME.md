# AI Director runtime

## Current implementation

- `DirectorPlanModels.kt` contains the persistable production brief, script, storyboard, and proposed-action schema.
- `DirectorRuntime.kt` defines the language-model provider boundary and a typed, allow-listed tool registry.
- The registry refuses to validate or execute an action unless its status is `APPROVED`, refuses unregistered action types, and validates the payload through the registered app tool before execution.
- `DirectorRuntimeTest.kt` covers approval gating, validation, execution, and missing tools.

## Provider strategy

The app must not require a paid API key for its essential editing workflow. Provider implementations will be pluggable:
1. On-device model adapter when a compatible runtime/model is available for the Android device.
2. Optional user-configured remote model adapter.
3. Manual editing remains fully usable when no model provider is configured.

A provider must return structured `DirectorPlan` data. The app validates and previews that plan before any action can run. No model-generated source code, shell commands, or arbitrary network requests are executable.

## Execution safety

Each action type is mapped to a specific app-owned `DirectorTool`. Tools validate target IDs, payload schema, resource limits, and project state. Asset downloads, destructive edits, narration generation, and rendering require explicit approval. Execution results are applied as immutable project updates so they can be autosaved and recorded in undo history.

## Not implemented yet

There is not yet a connected LLM, script-generation screen, research/citation service, or production tool implementation. The current work establishes the safe runtime boundary; it is not presented as a working AI director.
