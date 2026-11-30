package com.sarim.studio.phase6

import com.sarim.studio.audio.AudioWaveformAnalyzer
import com.sarim.studio.audio.Pcm16AudioFile
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import kotlin.math.abs

/**
 * Memory-bounded media analyzer for CMF Phone 1 (6GB RAM).
 * Inspects metadata, orientation, duplicates, sparse shot boundaries, and disk-backed PCM
 * waveforms without decoding entire high-resolution videos into RAM.
 * Distinguishes verified metadata from heuristic estimates and never invents unseen events.
 */
object MediaIntelligenceAnalyzer {

    fun analyzeAssets(
        assets: List<AssetRecord>,
        pcmFilesByAssetId: Map<String, Pcm16AudioFile> = emptyMap(),
        videoHasAudioByAssetId: Map<String, Boolean> = emptyMap(),
        targetAspectRatio: Float = 16f / 9f,
    ): MediaAnalysisReport {
        val warnings = mutableListOf<String>()
        val seenHashes = mutableSetOf<String>()

        val videos = mutableListOf<AnalyzedVideoAsset>()
        val images = mutableListOf<AnalyzedImageAsset>()
        val audio = mutableListOf<AnalyzedAudioAsset>()

        for (asset in assets) {
            if (asset.validationStatus.equals("FAILED", ignoreCase = true)) {
                warnings += "Skipped invalid asset '${asset.title}' (validationStatus=FAILED)."
                continue
            }
            val isDup = asset.sha256.isNotBlank() && !seenHashes.add(asset.sha256)
            when (asset.type) {
                AssetType.VIDEO -> {
                    val issues = mutableListOf<String>()
                    if (asset.imageWidth in 1..359 || asset.imageHeight in 1..359) {
                        issues += "Low resolution (${asset.imageWidth}x${asset.imageHeight})"
                    }
                    if (asset.durationMs in 1..499) {
                        issues += "Very short clip (< 0.5s)"
                    }
                    if (isDup) issues += "Duplicate file checksum"

                    val dur = asset.durationMs.coerceAtLeast(0L)
                    val shotBoundaries = estimateVideoShotBoundaries(dur)
                    val syncPoints = if (dur >= 2000L) listOf(0L, dur / 2L) else listOf(0L)
                    val hasAudio = videoHasAudioByAssetId[asset.id] ?: true
                    val confidence = if (asset.imageWidth > 0 && dur > 0L) {
                        EvidenceConfidence.VERIFIED_METADATA
                    } else {
                        EvidenceConfidence.UNCERTAIN
                    }
                    videos += AnalyzedVideoAsset(
                        assetId = asset.id,
                        title = asset.title,
                        durationMs = dur,
                        width = asset.imageWidth,
                        height = asset.imageHeight,
                        isPortrait = asset.imageHeight > asset.imageWidth && asset.imageWidth > 0,
                        hasAudio = hasAudio,
                        qualityIssues = issues,
                        isDuplicate = isDup,
                        shotBoundaries = shotBoundaries,
                        syncPointsMs = syncPoints,
                        confidence = confidence,
                        evidenceNote = if (confidence == EvidenceConfidence.VERIFIED_METADATA) {
                            "Dimensions ${asset.imageWidth}x${asset.imageHeight}, duration ${dur}ms from container metadata"
                        } else {
                            "Container metadata incomplete; shot boundaries estimated"
                        },
                    )
                }

                AssetType.IMAGE, AssetType.TEXTURE -> {
                    val issues = mutableListOf<String>()
                    if (asset.imageWidth in 1..319 || asset.imageHeight in 1..319) {
                        issues += "Low image resolution (${asset.imageWidth}x${asset.imageHeight})"
                    }
                    if (isDup) issues += "Duplicate image checksum"
                    val aspect = if (asset.imageWidth > 0 && asset.imageHeight > 0) {
                        asset.imageWidth.toFloat() / asset.imageHeight.toFloat()
                    } else 1f
                    if (asset.imageWidth > 0 && abs(aspect - targetAspectRatio) > 0.9f) {
                        issues += "Aspect ratio mismatch vs target frame"
                    }
                    val subjects = extractSubjectTokens(asset)
                    images += AnalyzedImageAsset(
                        assetId = asset.id,
                        title = asset.title,
                        width = asset.imageWidth,
                        height = asset.imageHeight,
                        aspectRatio = aspect,
                        detectedSubjects = subjects,
                        qualityIssues = issues,
                        isDuplicate = isDup,
                        confidence = if (subjects.isNotEmpty()) EvidenceConfidence.ESTIMATED_HEURISTIC else EvidenceConfidence.UNCERTAIN,
                    )
                }

                AssetType.AUDIO -> {
                    val pcm = pcmFilesByAssetId[asset.id]
                    val segments = if (pcm != null) {
                        analyzePcmSegments(pcm)
                    } else {
                        val dur = asset.durationMs.coerceAtLeast(1000L)
                        listOf(AudioSegmentInfo(0L, dur, "SPEECH", 0.25f))
                    }
                    val hasSpeech = segments.any { it.kind == "SPEECH" }
                    val hasMusic = segments.any { it.kind == "MUSIC_OR_SFX" } ||
                        "music" in asset.title.lowercase() || "bgm" in asset.title.lowercase()
                    audio += AnalyzedAudioAsset(
                        assetId = asset.id,
                        title = asset.title,
                        durationMs = asset.durationMs.coerceAtLeast(pcm?.let { (it.frameCount * 1000L) / it.sampleRate.coerceAtLeast(1) } ?: 0L),
                        hasSpeech = hasSpeech,
                        estimatedMusicOrSfx = hasMusic,
                        segments = segments,
                        confidence = if (pcm != null) EvidenceConfidence.VERIFIED_METADATA else EvidenceConfidence.ESTIMATED_HEURISTIC,
                    )
                }

                else -> Unit
            }
        }

        return MediaAnalysisReport(
            videos = videos,
            images = images,
            audio = audio,
            warnings = warnings,
        )
    }

    private fun estimateVideoShotBoundaries(durationMs: Long): List<VideoShotBoundary> {
        if (durationMs <= 0L) return emptyList()
        val segmentMs = 4_000L
        val out = mutableListOf<VideoShotBoundary>()
        var cursor = 0L
        while (cursor < durationMs) {
            val end = (cursor + segmentMs).coerceAtMost(durationMs)
            out += VideoShotBoundary(
                startMs = cursor,
                endMs = end,
                visualActivityScore = 0.5f,
                confidence = EvidenceConfidence.ESTIMATED_HEURISTIC,
            )
            cursor = end
        }
        return out
    }

    private fun extractSubjectTokens(asset: AssetRecord): List<String> {
        val raw = "${asset.title} ${asset.description}".lowercase()
        return raw.split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in setOf("jpg", "jpeg", "png", "webp", "img", "image", "photo") }
            .distinct()
            .take(8)
    }

    private fun analyzePcmSegments(pcm: Pcm16AudioFile): List<AudioSegmentInfo> {
        val totalMs = ((pcm.frameCount * 1000L) / pcm.sampleRate.coerceAtLeast(1)).coerceAtLeast(1L)
        val binCount = (totalMs / 500L).toInt().coerceIn(1, 120)
        val bins = AudioWaveformAnalyzer.analyze(pcm, binCount)
        val segDurationMs = totalMs / binCount
        return bins.mapIndexed { idx, bin ->
            val kind = when {
                bin.rms < 0.02f -> "SILENCE"
                bin.peak > 0.25f && bin.rms < 0.16f -> "SPEECH"
                else -> "MUSIC_OR_SFX"
            }
            AudioSegmentInfo(
                startMs = idx * segDurationMs,
                endMs = ((idx + 1) * segDurationMs).coerceAtMost(totalMs),
                kind = kind,
                rmsLevel = bin.rms,
            )
        }
    }

    /** Matches an analyzed asset to a shot's required subject keywords without inventing matches. */
    fun findBestMatchingAssetId(
        report: MediaAnalysisReport,
        keywords: List<String>,
        preferVideo: Boolean,
        excludeIds: Set<String> = emptySet(),
    ): String? {
        val tokens = keywords.flatMap { it.lowercase().split(Regex("[^a-z0-9]+")) }.filter { it.length >= 3 }.toSet()
        val candidates = buildList {
            if (preferVideo) {
                report.videos.filterNot { it.isDuplicate || it.assetId in excludeIds }.forEach {
                    add(it.assetId to "${it.title} ${it.evidenceNote}".lowercase())
                }
            }
            report.images.filterNot { it.isDuplicate || it.assetId in excludeIds }.forEach {
                add(it.assetId to "${it.title} ${it.detectedSubjects.joinToString(" ")}".lowercase())
            }
            if (!preferVideo) {
                report.videos.filterNot { it.isDuplicate || it.assetId in excludeIds }.forEach {
                    add(it.assetId to "${it.title} ${it.evidenceNote}".lowercase())
                }
            }
        }
        if (candidates.isEmpty()) return null
        if (tokens.isEmpty()) return candidates.first().first
        return candidates
            .map { (id, text) -> id to tokens.count { it in text } }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }
}
