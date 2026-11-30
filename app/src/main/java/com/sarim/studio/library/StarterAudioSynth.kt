package com.sarim.studio.library

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generates clean, deterministic, 100% original CC0-1.0 16-bit PCM WAV starter audio files
 * (whoosh, impact, UI click, chime, riser, and ambient drone) for offline preview and timeline use.
 */
object StarterAudioSynth {
    private const val SAMPLE_RATE = 22_050

    enum class StarterSoundKind(
        val assetId: String,
        val fileName: String,
        val title: String,
        val category: LibraryCategory,
        val subcategory: String,
        val durationMs: Long,
        val description: String,
    ) {
        WHOOSH("sfx_whoosh", "starter_whoosh.wav", "Air Whoosh", LibraryCategory.SOUND_EFFECTS, "Whooshes", 650L, "Smooth filtered air sweep for transitions"),
        IMPACT("sfx_impact", "starter_impact.wav", "Cinematic Impact", LibraryCategory.SOUND_EFFECTS, "Impacts", 850L, "Deep sub-bass thud for title hits"),
        UI_CLICK("sfx_ui_click", "starter_ui_click.wav", "Crisp UI Tap", LibraryCategory.SOUND_EFFECTS, "UI & Alerts", 160L, "Clean tactile interface tap"),
        CHIME("sfx_chime", "starter_chime.wav", "Insight Chime", LibraryCategory.SOUND_EFFECTS, "UI & Alerts", 900L, "Warm harmonic bell chime for callouts"),
        RISER("sfx_riser", "starter_riser.wav", "Tension Riser", LibraryCategory.SOUND_EFFECTS, "Cinematic", 1500L, "Rising tonal sweep before reveals"),
        AMBIENT_DRONE("mus_ambient_drone", "starter_ambient_pad.wav", "Cosmic Ambient Pad", LibraryCategory.LICENSED_MUSIC, "Ambient", 4000L, "Loopable warm ambient bed (CC0-1.0)"),
    }

    data class GeneratedAudioFile(
        val file: File,
        val byteSize: Long,
        val sha256: String,
        val durationMs: Long,
    )

    fun ensureGenerated(targetDir: File, kind: StarterSoundKind): GeneratedAudioFile {
        targetDir.mkdirs()
        val dest = File(targetDir, kind.fileName)
        if (!dest.isFile || dest.length() <= 44L) {
            val samples = synthesizeSamples(kind)
            writeWav16Mono(dest, SAMPLE_RATE, samples)
        }
        val bytes = dest.readBytes()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return GeneratedAudioFile(
            file = dest,
            byteSize = bytes.size.toLong(),
            sha256 = sha,
            durationMs = kind.durationMs,
        )
    }

    fun synthesizeSamples(kind: StarterSoundKind): ShortArray {
        val count = ((SAMPLE_RATE * kind.durationMs) / 1000L).toInt().coerceAtLeast(1)
        val out = ShortArray(count)
        val rng = Random(kind.ordinal * 7919 + 4151)
        var filteredNoise = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val u = i.toDouble() / count
            val sample = when (kind) {
                StarterSoundKind.WHOOSH -> {
                    val env = sin(PI * u).let { it * it }
                    val white = rng.nextDouble(-1.0, 1.0)
                    val alpha = 0.06 + 0.25 * sin(PI * u)
                    filteredNoise += alpha * (white - filteredNoise)
                    filteredNoise * env * 0.85
                }
                StarterSoundKind.IMPACT -> {
                    val env = exp(-t * 5.2)
                    val freq = 115.0 * exp(-t * 4.0) + 38.0
                    val sub = sin(2.0 * PI * freq * t)
                    val snap = if (t < 0.04) rng.nextDouble(-0.4, 0.4) * (1.0 - t / 0.04) else 0.0
                    (sub * 0.82 + snap) * env
                }
                StarterSoundKind.UI_CLICK -> {
                    val env = exp(-t * 45.0)
                    sin(2.0 * PI * 1450.0 * t) * 0.55 * env + sin(2.0 * PI * 2900.0 * t) * 0.25 * env
                }
                StarterSoundKind.CHIME -> {
                    val env = exp(-t * 4.2) * (1.0 - exp(-t * 140.0))
                    (0.55 * sin(2.0 * PI * 660.0 * t) + 0.30 * sin(2.0 * PI * 990.0 * t) + 0.15 * sin(2.0 * PI * 1320.0 * t)) * env
                }
                StarterSoundKind.RISER -> {
                    val env = (u * u) * (1.0 - exp(-t * 25.0)) * if (u > 0.94) (1.0 - u) / 0.06 else 1.0
                    val freq = 140.0 + 620.0 * u * u
                    (0.65 * sin(2.0 * PI * freq * t) + 0.25 * sin(2.0 * PI * (freq * 1.5) * t)) * env
                }
                StarterSoundKind.AMBIENT_DRONE -> {
                    val fadeIn = (t / 0.35).coerceIn(0.0, 1.0)
                    val fadeOut = ((kind.durationMs / 1000.0 - t) / 0.45).coerceIn(0.0, 1.0)
                    val env = fadeIn * fadeOut * 0.45
                    val root = sin(2.0 * PI * 110.0 * t)
                    val fifth = sin(2.0 * PI * 165.0 * t) * 0.55
                    val octave = sin(2.0 * PI * 220.0 * t + 0.3 * sin(2.0 * PI * 0.5 * t)) * 0.35
                    (root + fifth + octave) * env
                }
            }
            out[i] = (sample.coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun writeWav16Mono(file: File, sampleRate: Int, samples: ShortArray) {
        val dataSize = samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // mono
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()
        val body = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { body.putShort(it) }
        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(body.array())
        }
    }
}
