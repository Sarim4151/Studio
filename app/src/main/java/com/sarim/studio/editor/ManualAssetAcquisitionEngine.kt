package com.sarim.studio.editor

import com.sarim.studio.data.RasterImageFilter
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetRequirementMediaType
import com.sarim.studio.model.AssetRequirementStatus
import com.sarim.studio.model.AssetSourceCandidate
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.SceneAssetRequirement
import com.sarim.studio.model.SceneImage
import com.sarim.studio.model.SceneImageFit
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import java.io.File
import java.net.URLEncoder
import kotlin.math.ceil

/**
 * Manages missing-asset requirements, manual media validation, automatic scene recognition/matching,
 * first-class scene attachment, reassignment, replacement, and library categorization.
 * Works fully offline without requiring Gemini; optionally incorporates Gemini semantic scores.
 */
object ManualAssetAcquisitionEngine {
    data class AssetMatchSuggestion(
        val requirementId: String,
        val sceneId: String,
        val sceneNumber: Int,
        val sceneName: String,
        val confidencePercent: Int,
        val uncertain: Boolean,
        val matchedSignals: List<String>,
    )

    data class ManualMediaValidationResult(
        val valid: Boolean,
        val mediaType: AssetType?,
        val normalizedMimeType: String,
        val reason: String,
    )

    data class LibraryCategories(
        val importedImages: List<AssetRecord>,
        val importedVideos: List<AssetRecord>,
        val autoDownloaded: List<AssetRecord>,
        val assignedToScenes: List<AssetRecord>,
        val unmatched: List<AssetRecord>,
        val unused: List<AssetRecord>,
        val invalid: List<AssetRecord>,
    )

    /** Logical StudioAssets category path for predictable app-managed organization. */
    fun logicalCategoryPath(record: AssetRecord, isAssigned: Boolean): String = when {
        record.validationStatus.equals("FAILED", true) -> "StudioAssets/Unmatched"
        isAssigned -> "StudioAssets/ProjectAssets"
        record.type == AssetType.VIDEO -> "StudioAssets/Videos"
        record.type == AssetType.IMAGE -> "StudioAssets/Images"
        else -> "StudioAssets/Imported"
    }

    /**
     * Builds or refreshes per-scene visual asset requirements from the project's scenes,
     * storyboard shots, and visual hints while preserving existing attached requirements.
     */
    fun buildMissingRequirements(
        project: StudioProject,
        failedCandidatesByScene: Map<String, List<AssetSourceCandidate>> = emptyMap(),
        autoFailureReasonByScene: Map<String, String> = emptyMap(),
        autoAttempted: Boolean = false,
        availableAssetIds: Set<String>? = null,
    ): List<SceneAssetRequirement> {
        val existingByScene = project.assetRequirements.associateBy { it.sceneId }
        val storyboardByScene = project.directorPlan?.storyboard.orEmpty().associateBy { it.id }
        val aspectRatio = formatAspectRatio(project.width, project.height)
        val minRes = if (project.width >= project.height) "1280x720" else "720x1280"

        return project.scenes.mapIndexed { index, scene ->
            val sceneNum = index + 1
            val existing = existingByScene[scene.id]
            val storyboardScene = storyboardByScene[scene.id]
            val attachedImgId = scene.images.firstOrNull()?.assetId
            val attachedVidId = scene.tracks.filter { it.kind == TimelineTrackKind.VIDEO }
                .flatMap { it.clips }.firstOrNull { !it.assetId.isNullOrBlank() }?.assetId
            val currentAttachedId = attachedVidId ?: attachedImgId
            val fileStillAvailable = currentAttachedId != null &&
                (availableAssetIds == null || currentAttachedId in availableAssetIds)

            val headline = scene.graphics.firstOrNull {
                it.kind == GraphicElementKind.TEXT && it.visible && it.y in 0.25f..0.60f
            }?.text?.trim().orEmpty()
            val shotDescription = storyboardScene?.shots?.firstOrNull()?.description?.trim().orEmpty()
            val visualHints = scene.visualSearchHints.filter(String::isNotBlank)

            val depictionCore = when {
                shotDescription.isNotBlank() && !shotDescription.startsWith("Animated typography", true) -> shotDescription
                visualHints.isNotEmpty() -> visualHints.take(2).joinToString(" · ")
                headline.isNotBlank() -> headline
                else -> "${project.title} — ${scene.title}"
            }.take(220)
            val depiction = "$depictionCore — required for Scene $sceneNum."
            val needReason = storyboardScene?.purpose?.trim()?.takeIf { it.isNotBlank() }
                ?: "Visual backing for Scene $sceneNum (${scene.title}) in '${project.title}'."

            val keywords = buildKeywords(project.title, scene.title, depictionCore, visualHints)
            val primaryQuery = keywords.take(4).joinToString(" ").ifBlank { project.title }
            val explicitCandidates = failedCandidatesByScene[scene.id].orEmpty()
                .ifEmpty { existing?.candidates.orEmpty() }
            val candidates = if (explicitCandidates.isNotEmpty()) {
                explicitCandidates
            } else {
                buildLegitimateSearchSuggestions(primaryQuery, sceneNum)
            }

            val failureReason = autoFailureReasonByScene[scene.id]
                ?: existing?.autoFailureReason.orEmpty()
            val wasAttempted = autoAttempted || (existing?.autoDownloadAttempted == true)
            val hasDirectDownload = candidates.any { !it.directDownloadUrl.isNullOrBlank() }

            val status = when {
                fileStillAvailable -> AssetRequirementStatus.ATTACHED
                currentAttachedId != null && !fileStillAvailable -> AssetRequirementStatus.MANUAL_DOWNLOAD_REQUIRED
                wasAttempted && failureReason.isNotBlank() -> AssetRequirementStatus.MANUAL_DOWNLOAD_REQUIRED
                hasDirectDownload -> AssetRequirementStatus.DOWNLOAD_AVAILABLE
                else -> AssetRequirementStatus.NEEDED
            }
            val effectiveFailure = when {
                currentAttachedId != null && !fileStillAvailable ->
                    "Previously attached asset file is missing; re-import or replace it."
                else -> failureReason
            }

            SceneAssetRequirement(
                id = existing?.id ?: "req-scene-${sceneNum.toString().padStart(3, '0')}",
                sceneId = scene.id,
                sceneNumber = sceneNum,
                sceneName = scene.title,
                mediaType = existing?.mediaType ?: AssetRequirementMediaType.IMAGE,
                depiction = depiction,
                sceneNeedReason = needReason,
                searchKeywords = keywords,
                preferredAspectRatio = aspectRatio,
                minRecommendedResolution = minRes,
                preferredFormat = if (existing?.mediaType == AssetRequirementMediaType.VIDEO) "MP4 (H.264)" else "JPEG / PNG / WebP",
                autoDownloadAttempted = wasAttempted,
                autoFailureReason = effectiveFailure,
                candidates = candidates,
                status = status,
                attachedAssetId = if (fileStillAvailable) currentAttachedId else null,
                previousAssetIds = existing?.previousAssetIds.orEmpty(),
            )
        }
    }

    /** Generates legitimate browser search links when no direct download URL is available. */
    fun buildLegitimateSearchSuggestions(query: String, sceneNumber: Int): List<AssetSourceCandidate> {
        val encoded = URLEncoder.encode(query.trim().ifBlank { "science" }, Charsets.UTF_8.name())
        return listOf(
            AssetSourceCandidate(
                provider = "Wikimedia Commons",
                title = "Search Wikimedia Commons for \"$query\"",
                sourcePageUrl = "https://commons.wikimedia.org/w/index.php?search=$encoded&title=Special:MediaSearch&type=image",
                directDownloadUrl = null,
                searchUrl = "https://commons.wikimedia.org/w/index.php?search=$encoded&title=Special:MediaSearch&type=image",
                licenseId = "ITEM-SPECIFIC-OPEN-LICENSE",
                recommendationReason = "Free science diagrams and photographs for Scene $sceneNumber (verify per-file license).",
            ),
            AssetSourceCandidate(
                provider = "Openverse",
                title = "Search Openverse for \"$query\"",
                sourcePageUrl = "https://openverse.org/search/image?q=$encoded",
                directDownloadUrl = null,
                searchUrl = "https://openverse.org/search/image?q=$encoded",
                licenseId = "ITEM-SPECIFIC-CC-LICENSE",
                recommendationReason = "Curated Creative Commons images for Scene $sceneNumber.",
            ),
            AssetSourceCandidate(
                provider = "Pixabay",
                title = "Search Pixabay images & videos for \"$query\"",
                sourcePageUrl = "https://pixabay.com/images/search/$encoded/",
                directDownloadUrl = null,
                searchUrl = "https://pixabay.com/videos/search/$encoded/",
                licenseId = "PIXABAY-CONTENT-LICENSE",
                recommendationReason = "Free stock photos and MP4 footage for Scene $sceneNumber.",
            ),
            AssetSourceCandidate(
                provider = "NASA Image and Video Library",
                title = "Search NASA media for \"$query\"",
                sourcePageUrl = "https://images.nasa.gov/search?q=$encoded",
                directDownloadUrl = null,
                searchUrl = "https://images.nasa.gov/search?q=$encoded",
                licenseId = "NASA-MEDIA-TERMS-REVIEW",
                recommendationReason = "Official space and Earth science imagery for Scene $sceneNumber.",
            ),
        )
    }

    /**
     * Validates a manually selected file by checking size, extension, MIME type, and file header
     * magic bytes (JPEG/PNG/WebP for images, `ftyp` ISO-BMFF box for MP4/MOV videos).
     * Never modifies or deletes the user's original file.
     */
    fun validateManualMediaFile(
        file: File,
        mimeType: String,
        fileName: String,
        maxImageBytes: Long = 25_000_000L,
        maxVideoBytes: Long = 150_000_000L,
    ): ManualMediaValidationResult {
        if (!file.isFile) {
            return ManualMediaValidationResult(false, null, mimeType, "Selected file does not exist or cannot be read.")
        }
        val size = file.length()
        if (size <= 0L) {
            return ManualMediaValidationResult(false, null, mimeType, "Selected file is empty.")
        }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val cleanMime = mimeType.substringBefore(';').trim().lowercase()

        if (ext in setOf("svg", "pdf", "djvu", "exe", "apk", "txt", "json", "html") ||
            cleanMime.contains("svg") || cleanMime.contains("pdf")
        ) {
            return ManualMediaValidationResult(false, null, cleanMime, "Unsupported format ($ext / $cleanMime). Import JPEG, PNG, WebP, or MP4.")
        }

        val header = ByteArray(16)
        val readCount = runCatching { file.inputStream().use { it.read(header) } }.getOrDefault(0)
        if (readCount < 12) {
            return ManualMediaValidationResult(false, null, cleanMime, "File is truncated or corrupted (too small to be valid media).")
        }

        val isJpeg = header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
        val isPng = header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        val isWebp = String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WEBP"
        val isMp4 = String(header, 4, 4, Charsets.US_ASCII) == "ftyp"

        if (isJpeg || isPng || isWebp) {
            if (size > maxImageBytes) {
                return ManualMediaValidationResult(false, AssetType.IMAGE, cleanMime, "Image exceeds the ${maxImageBytes / 1_000_000L} MB limit.")
            }
            val detectedMime = when {
                isJpeg -> "image/jpeg"
                isPng -> "image/png"
                else -> "image/webp"
            }
            if (cleanMime.startsWith("video/")) {
                return ManualMediaValidationResult(false, null, cleanMime, "MIME mismatch: file declares video but contains image bytes.")
            }
            return ManualMediaValidationResult(true, AssetType.IMAGE, detectedMime, "Valid raster image ($detectedMime).")
        }

        if (isMp4) {
            if (size > maxVideoBytes) {
                return ManualMediaValidationResult(false, AssetType.VIDEO, cleanMime, "Video exceeds the ${maxVideoBytes / 1_000_000L} MB limit.")
            }
            if (cleanMime.startsWith("image/")) {
                return ManualMediaValidationResult(false, null, cleanMime, "MIME mismatch: file declares image but contains MP4 video bytes.")
            }
            return ManualMediaValidationResult(true, AssetType.VIDEO, "video/mp4", "Valid MP4 video container.")
        }

        return ManualMediaValidationResult(
            false,
            null,
            cleanMime,
            "File header is corrupted or not a supported JPEG, PNG, WebP, or MP4 media file.",
        )
    }

    /**
     * Recognizes and ranks candidate scene matches for an imported file using:
     * filename/requirement IDs, scene numbers (`scene_004_...`), scene names/descriptions/keywords,
     * media type, resolution/aspect ratio, and optional Gemini semantic scores (0..25).
     * Never requires Gemini and flags uncertain (<70%) matches for user confirmation.
     */
    fun matchImportedAssetToRequirements(
        asset: AssetRecord,
        project: StudioProject,
        geminiSemanticScores: Map<String, Int> = emptyMap(),
    ): List<AssetMatchSuggestion> {
        val requirements = project.assetRequirements.ifEmpty { buildMissingRequirements(project) }
        val fileTokens = tokens("${asset.title} ${asset.description}")
        val lowerName = asset.title.lowercase()
        val sceneNumFromName = Regex("""(?:scene|sc)[_\-\s]*0*(\d{1,3})""", RegexOption.IGNORE_CASE)
            .find(lowerName)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val targetAspect = project.width.toFloat().coerceAtLeast(1f) / project.height.toFloat().coerceAtLeast(1f)

        return requirements.map { req ->
            var score = 0
            val signals = mutableListOf<String>()

            if (lowerName.contains(req.id.lowercase())) {
                score += 55
                signals += "exact requirement ID (${req.id})"
            }
            if (sceneNumFromName != null && sceneNumFromName == req.sceneNumber) {
                score += 45
                signals += "filename scene number (Scene ${req.sceneNumber})"
            }
            val reqTokens = tokens("${req.sceneName} ${req.depiction} ${req.searchKeywords.joinToString(" ")}")
            val overlap = fileTokens.intersect(reqTokens)
            if (overlap.isNotEmpty()) {
                val kwBonus = (overlap.size * 15).coerceAtMost(40)
                score += kwBonus
                signals += "keywords: ${overlap.take(4).joinToString(", ")}"
            }
            val mediaMatches = (asset.type == AssetType.VIDEO && req.mediaType == AssetRequirementMediaType.VIDEO) ||
                (asset.type == AssetType.IMAGE && req.mediaType != AssetRequirementMediaType.VIDEO)
            if (mediaMatches) {
                score += 8
                signals += "media type match"
            } else {
                score -= 15
            }
            if (asset.imageWidth > 0 && asset.imageHeight > 0) {
                val ratio = asset.imageWidth.toFloat() / asset.imageHeight.toFloat()
                if (kotlin.math.abs(ratio - targetAspect) / targetAspect <= 0.25f) {
                    score += 7
                    signals += "aspect ratio match"
                }
            }
            val geminiBoost = (geminiSemanticScores[req.id] ?: geminiSemanticScores[req.sceneId] ?: 0).coerceIn(0, 25)
            if (geminiBoost > 0) {
                score += geminiBoost
                signals += "Gemini semantic match (+$geminiBoost)"
            }
            val clamped = score.coerceIn(0, 100)
            AssetMatchSuggestion(
                requirementId = req.id,
                sceneId = req.sceneId,
                sceneNumber = req.sceneNumber,
                sceneName = req.sceneName,
                confidencePercent = clamped,
                uncertain = clamped < 70,
                matchedSignals = signals,
            )
        }.sortedByDescending { it.confidencePercent }
    }

    /**
     * Attaches a validated image or video asset to the target scene as a first-class asset,
     * preserving scene association and updating the requirement lifecycle cleanly.
     * Supports attaching the same asset to multiple scenes and replacing previous assets.
     */
    fun attachAssetToScene(
        project: StudioProject,
        asset: AssetRecord,
        sceneId: String,
        assetUri: String,
        requirementId: String? = null,
        durationMs: Long? = null,
    ): StudioProject {
        require(asset.validationStatus != "FAILED") { "Cannot attach an invalid asset to a scene" }
        require(project.scenes.any { it.id == sceneId }) { "Target scene not found" }

        val updatedScenes = project.scenes.map { scene ->
            if (scene.id != sceneId) scene else {
                when (asset.type) {
                    AssetType.IMAGE -> {
                        val layer = StudioLayer(name = "Image · ${asset.title.take(32)}", kind = LayerKind.IMAGE)
                        val sceneImage = SceneImage(
                            assetId = asset.id,
                            layerId = layer.id,
                            textureRelativePath = asset.relativePath,
                            x = 0.5f,
                            y = 0.5f,
                            width = 0.86f,
                            height = 0.86f,
                            endFrameExclusive = scene.durationFrames.coerceAtLeast(1),
                            fit = SceneImageFit.CONTAIN,
                        )
                        val track = TimelineTrack(
                            name = layer.name,
                            kind = TimelineTrackKind.IMAGE,
                            clips = listOf(
                                TimelineClip(
                                    layerId = layer.id,
                                    startFrame = 0,
                                    durationFrames = scene.durationFrames.coerceAtLeast(1),
                                    sourceUri = assetUri,
                                    assetId = asset.id,
                                    sourceMimeType = asset.mimeType,
                                    sourceWidth = asset.imageWidth.takeIf { it > 0 },
                                    sourceHeight = asset.imageHeight.takeIf { it > 0 },
                                ),
                            ),
                        )
                        scene.copy(
                            layers = scene.layers + layer,
                            images = scene.images.filterNot { it.assetId == asset.id } + sceneImage,
                            tracks = scene.tracks + track,
                        )
                    }
                    AssetType.VIDEO -> {
                        val effectiveDuration = durationMs ?: asset.durationMs.takeIf { it > 0L }
                        val clipFrames = effectiveDuration?.let {
                            ceil(it.toDouble() * project.framesPerSecond / 1000.0).toLong()
                                .coerceIn(1L, scene.durationFrames.toLong()).toInt()
                        } ?: scene.durationFrames.coerceAtLeast(1)
                        val layer = StudioLayer(name = "Footage · ${asset.title.take(32)}", kind = LayerKind.VIDEO)
                        val track = TimelineTrack(
                            name = layer.name,
                            kind = TimelineTrackKind.VIDEO,
                            clips = listOf(
                                TimelineClip(
                                    layerId = layer.id,
                                    startFrame = 0,
                                    durationFrames = clipFrames,
                                    sourceUri = assetUri,
                                    assetId = asset.id,
                                    sourceMimeType = asset.mimeType,
                                    sourceDurationMs = effectiveDuration,
                                    sourceWidth = asset.imageWidth.takeIf { it > 0 },
                                    sourceHeight = asset.imageHeight.takeIf { it > 0 },
                                ),
                            ),
                        )
                        scene.copy(
                            layers = scene.layers + layer,
                            tracks = scene.tracks + track,
                        )
                    }
                    else -> throw IllegalArgumentException("Only validated image and video assets can be attached to scenes")
                }
            }
        }

        val baseReqs = project.assetRequirements.ifEmpty { buildMissingRequirements(project) }
        val updatedReqs = baseReqs.map { req ->
            val matches = (requirementId != null && req.id == requirementId) || req.sceneId == sceneId
            if (!matches) req else {
                val previous = if (req.attachedAssetId != null && req.attachedAssetId != asset.id) {
                    (req.previousAssetIds + req.attachedAssetId).distinct()
                } else {
                    req.previousAssetIds
                }
                req.copy(
                    status = AssetRequirementStatus.ATTACHED,
                    attachedAssetId = asset.id,
                    previousAssetIds = previous,
                    autoFailureReason = "",
                )
            }
        }
        return project.copy(
            scenes = updatedScenes,
            assetRequirements = updatedReqs,
            productionAuditNotes = (project.productionAuditNotes +
                "Attached ${asset.type.name.lowercase()} '${asset.title}' (${asset.provider}) to scene ${project.scenes.first { it.id == sceneId }.title}.")
                .distinct().takeLast(200),
        )
    }

    /** Detaches an asset from a scene without deleting the asset from the library (marks it unused). */
    fun detachAssetFromScene(
        project: StudioProject,
        sceneId: String,
        assetId: String,
    ): StudioProject {
        val updatedScenes = project.scenes.map { scene ->
            if (scene.id != sceneId) scene else {
                val remainingImages = scene.images.filterNot { it.assetId == assetId }
                val remainingTracks = scene.tracks.mapNotNull { track ->
                    val keptClips = track.clips.filterNot { it.assetId == assetId }
                    if (track.clips.isNotEmpty() && keptClips.isEmpty()) null else track.copy(clips = keptClips)
                }
                scene.copy(images = remainingImages, tracks = remainingTracks)
            }
        }
        val updatedReqs = project.assetRequirements.map { req ->
            if (req.sceneId == sceneId && req.attachedAssetId == assetId) {
                req.copy(
                    status = AssetRequirementStatus.NEEDED,
                    attachedAssetId = null,
                    previousAssetIds = (req.previousAssetIds + assetId).distinct(),
                )
            } else req
        }
        return project.copy(scenes = updatedScenes, assetRequirements = updatedReqs)
    }

    /** Reassigns an already-imported asset from one scene to another safely. */
    fun reassignAsset(
        project: StudioProject,
        asset: AssetRecord,
        assetUri: String,
        fromSceneId: String,
        toSceneId: String,
    ): StudioProject {
        val detached = detachAssetFromScene(project, fromSceneId, asset.id)
        return attachAssetToScene(detached, asset, toSceneId, assetUri)
    }

    /** Categorizes all library assets into clear user-facing groups. */
    fun categorizeLibraryAssets(
        assets: List<AssetRecord>,
        project: StudioProject,
    ): LibraryCategories {
        val assignedIds = buildSet {
            project.scenes.forEach { scene ->
                scene.images.forEach { add(it.assetId) }
                scene.tracks.flatMap { it.clips }.mapNotNull { it.assetId }.forEach { add(it) }
            }
            project.assetRequirements.mapNotNull { it.attachedAssetId }.forEach { add(it) }
        }
        val invalid = assets.filter { it.validationStatus.equals("FAILED", true) }
        val valid = assets.filterNot { it.validationStatus.equals("FAILED", true) }
        val importedImages = valid.filter { it.type == AssetType.IMAGE && it.provider.equals("Local import", true) }
        val importedVideos = valid.filter { it.type == AssetType.VIDEO && it.provider.equals("Local import", true) }
        val autoDownloaded = valid.filter { !it.provider.equals("Local import", true) }
        val assigned = valid.filter { it.id in assignedIds }
        val unused = valid.filter { it.id !in assignedIds }
        val unmatched = unused.filter { it.provider.equals("Local import", true) }
        return LibraryCategories(
            importedImages = importedImages,
            importedVideos = importedVideos,
            autoDownloaded = autoDownloaded,
            assignedToScenes = assigned,
            unmatched = unmatched,
            unused = unused,
            invalid = invalid,
        )
    }

    private fun formatAspectRatio(width: Int, height: Int): String = when {
        width <= 0 || height <= 0 -> "16:9"
        kotlin.math.abs(width.toFloat() / height - 16f / 9f) < 0.08f -> "16:9"
        kotlin.math.abs(width.toFloat() / height - 9f / 16f) < 0.08f -> "9:16"
        kotlin.math.abs(width.toFloat() / height - 1f) < 0.08f -> "1:1"
        else -> "${width}:${height}"
    }

    private fun buildKeywords(
        topic: String,
        sceneTitle: String,
        depiction: String,
        hints: List<String>,
    ): List<String> =
        (hints.flatMap(::tokens) + tokens(depiction) + tokens(sceneTitle) + tokens(topic))
            .distinct()
            .take(8)

    private val stopWords = setOf(
        "the", "and", "for", "with", "from", "that", "this", "scene", "required",
        "animated", "visual", "beat", "opening", "takeaway", "chapter", "idea", "about",
        "how", "are", "was", "were", "what", "why", "when", "where", "who", "born",
        "into", "over", "under", "your", "our", "all", "can", "will", "not", "use", "only",
    )

    private fun tokens(text: String): Set<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 && it !in stopWords }
            .map { t ->
                when {
                    t.length > 5 && t.endsWith("ies") -> t.dropLast(3) + "y"
                    t.length > 4 && t.endsWith("s") -> t.dropLast(1)
                    else -> t
                }
            }.toSet()
}
