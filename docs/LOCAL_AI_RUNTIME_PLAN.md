# Local AI runtime plan

## Fixed visual-generation decision

Studio will not require or bundle an AI image-generation or video-generation model. No diffusion model is part of the required application workflow. Visuals are obtained from online asset providers or created with Studio's deterministic procedural graphics and animation engine.

## Local AI responsibilities

Local AI is an assistant to the production pipeline, not the renderer. It can help:
- Structure a topic into a research outline and a sourced-claim checklist.
- Draft and revise narration.
- Propose scene breakdowns, shot descriptions and timing.
- Convert approved creative direction into validated, typed scene instructions.
- Tag, classify and search the user's existing local asset catalogue.
- Prepare subtitle text and metadata.

AI-generated factual claims must not be treated as verified. Scientific and documentary scripts require source-backed review.

## Candidate text model

Initial benchmark candidate: Qwen2.5-0.5B-Instruct in a suitable 4-bit quantized format. It is a candidate, not yet an adopted dependency. Benchmark model size, peak resident memory, first-token latency, tokens/second, structured-output reliability, thermal behaviour and battery use on the CMF Phone 1.

Runtime evaluation:
1. MLC LLM Android integration as the first GPU/runtime candidate.
2. llama.cpp Android/ARM64 as a possible CPU or compatibility fallback.
3. Keep model/runtime behind a Studio-owned interface so the project format does not depend on one vendor.

Only one local language model should be loaded at a time. Start with a bounded 2K-4K context benchmark; tune after measuring real tasks. Model weights should be optional downloads, not embedded in the base APK. If the model is absent or memory is constrained, editing/rendering must continue normally.

## Speech

Evaluate Piper-compatible voices and sherpa-onnx Android for offline text-to-speech, speech recognition and alignment. Bundle only a small permissively distributable voice/model set if the voice licence allows it; otherwise provide optional model downloads with clear terms. Keep speech models unloaded outside speech tasks.

## No mandatory paid cloud AI

Core project editing, procedural graphics, asset management, preview and export must work without paid API keys. Optional online research or generation integrations may supplement but cannot be required.

## Production integration gate

A model is not integrated merely because a dependency or demo screen exists. It must be called from the real production workflow, return schema-validated output, handle cancellation/errors, release resources, and have tests for fallback when the model is unavailable.
