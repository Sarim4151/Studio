# Automatic narration audio

The automatic motion-graphics workflow can synthesize its generated narration draft using Android's installed TextToSpeech engine.

- It selects an installed voice that declares no network requirement; it does not send script text to a remote speech service.
- The same voice and speech-rate settings are held for every beat in one synthesis session.
- Each storyboard beat is synthesized to a separate WAV file in app-private project storage.
- Files are attached to their matching scenes as editable AUDIO tracks and clips.
- Re-running synthesis replaces the generated narration track in each matching scene rather than stacking duplicate tracks.
- If synthesized speech is longer than its original scene, the scene and project duration are extended instead of silently trimming the spoken audio.
- The generated audio is local app data and remains available while the project is on the device.

## Limitations

- Voice quality, available languages and offline support depend on the Android TTS engine and installed voice packages.
- The same voice is held within one synthesis session, but identical voices across different devices or TTS engine updates are not guaranteed.
- The structural narration script is still marked NOT_REVIEWED. Synthesis does not fact-check it.
- This first integration creates scene-local clips. Final master-timeline mixing, loudness normalization and segment-safe narration continuity remain separate pipeline responsibilities.
- If no offline voice is installed for the device, synthesis fails with an actionable message instead of silently using a network voice.
