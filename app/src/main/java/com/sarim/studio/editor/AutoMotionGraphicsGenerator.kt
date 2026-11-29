package com.sarim.studio.editor

import com.sarim.studio.ai.DirectorPlan
import com.sarim.studio.ai.ProductionBrief
import com.sarim.studio.ai.StoryboardScene
import com.sarim.studio.ai.StoryboardShot
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.CameraKeyframe
import com.sarim.studio.model.SceneCamera
import com.sarim.studio.model.ParticleEmitter
import com.sarim.studio.model.SceneImage
import com.sarim.studio.model.SceneImageFit
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlin.math.ceil

enum class AutoMotionStyle { MIDNIGHT, NEON, EDITORIAL, SCIENCE }
enum class AutoMotionPreset { EXPLAINER, SOCIAL_PROMO, INFOGRAPHIC, KINETIC_TYPE }

data class AutoMotionDataPoint(val label: String, val value: Float) {
    init {
        require(label.isNotBlank() && label.length <= 24)
        require(value.isFinite() && value >= 0f)
    }
}

data class AutoMotionBrief(
    val topic: String,
    val keyPoints: List<String> = emptyList(),
    val durationSeconds: Int = 60,
    val style: AutoMotionStyle = AutoMotionStyle.MIDNIGHT,
    val preset: AutoMotionPreset = AutoMotionPreset.EXPLAINER,
    val dataPoints: List<AutoMotionDataPoint> = emptyList(),
    /** Optional model-directed storyboard; visual generation remains bounded and procedural. */
    val directorStoryboard: List<StoryboardScene> = emptyList(),
) {
    init {
        require(topic.isNotBlank()) { "Enter a topic" }
        require(durationSeconds in 15..7200) { "Duration must be 15 seconds to 2 hours" }
        require(keyPoints.size <= 24) { "Use no more than 24 key points" }
        require(keyPoints.none { it.length > 180 }) { "Each key point must be 180 characters or fewer" }
        require(dataPoints.size <= 8) { "Use no more than eight chart data points" }
        require(directorStoryboard.size <= 120) { "Storyboard contains too many scenes" }
        require(directorStoryboard.sumOf { it.shots.size } <= 600) { "Storyboard contains too many shots" }
        require(directorStoryboard.all { scene ->
            scene.title.length <= 120 && scene.purpose.length <= 1000 &&
                scene.shots.all { shot ->
                    shot.description.length <= 1000 &&
                        shot.visualElements.size <= 20 &&
                        shot.visualElements.all { it.length <= 160 }
                }
        }) { "Storyboard text exceeds the supported limits" }
    }
}

/**
 * Generates an editable, deterministic motion-graphics sequence from user-supplied text.
 * It deliberately does not invent facts, narration, statistics, or research claims.
 */
object AutoMotionGraphicsGenerator {
    private data class Palette(val background: Int, val foreground: Int, val muted: Int, val accent: Int, val accent2: Int)

    fun generateInto(project: StudioProject, brief: AutoMotionBrief): StudioProject {
        val palette = palette(brief.style)
        val fps = project.framesPerSecond.coerceIn(1, 60)
        val totalFrames = (brief.durationSeconds.toLong() * fps).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val preferredSceneSeconds = when (brief.preset) {
            AutoMotionPreset.EXPLAINER -> if (brief.durationSeconds <= 60) 8 else 15
            AutoMotionPreset.SOCIAL_PROMO -> 6
            AutoMotionPreset.INFOGRAPHIC -> 12
            AutoMotionPreset.KINETIC_TYPE -> 7
        }
        // A supplied Director storyboard is the scene plan, not merely visual guidance.
        // Preserve its scene boundaries; use automatic pacing only when no storyboard exists.
        val sceneCount = brief.directorStoryboard.takeIf { it.isNotEmpty() }
            ?.size?.coerceIn(2, 120)
            ?: ceil(brief.durationSeconds.toDouble() / preferredSceneSeconds).toInt().coerceIn(2, 120)
        val baseFrames = totalFrames / sceneCount
        val remainder = totalFrames % sceneCount
        val points = brief.keyPoints.map(String::trim).filter(String::isNotEmpty)
        val scenes = (0 until sceneCount).map { index ->
            val frames = baseFrames + if (index < remainder) 1 else 0
            val isOpening = index == 0
            val isClosing = index == sceneCount - 1
            val point = when {
                isOpening -> brief.topic.trim()
                isClosing -> "The key idea"
                points.isNotEmpty() -> points[(index - 1).coerceAtLeast(0) % points.size]
                else -> listOf(
                    "The central question",
                    "The main idea",
                    "How the pieces connect",
                    "What to remember",
                )[(index - 1).coerceAtLeast(0) % 4]
            }
            val fallbackTitle = when (brief.preset) {
                AutoMotionPreset.EXPLAINER -> when {
                    isOpening -> "Opening"
                    isClosing -> "Takeaway"
                    else -> "Chapter ${index.toString().padStart(2, '0')}"
                }
                AutoMotionPreset.SOCIAL_PROMO -> when {
                    isOpening -> "Hook"
                    isClosing -> "Call to action"
                    else -> "Benefit ${index.toString().padStart(2, '0')}"
                }
                AutoMotionPreset.INFOGRAPHIC -> when {
                    isOpening -> "Overview"
                    isClosing -> "Summary"
                    else -> "Infographic ${index.toString().padStart(2, '0')}"
                }
                AutoMotionPreset.KINETIC_TYPE -> when {
                    isOpening -> "Title sequence"
                    isClosing -> "Sign off"
                    else -> "Type sequence ${index.toString().padStart(2, '0')}"
                }
            }
            val directorScene = brief.directorStoryboard.takeIf { it.isNotEmpty() }
                ?.get((index.toLong() * brief.directorStoryboard.size / sceneCount)
                    .toInt().coerceIn(0, brief.directorStoryboard.lastIndex))
            val sceneTitle = directorScene?.title?.trim()?.take(64)?.ifBlank { fallbackTitle } ?: fallbackTitle
            val visualHeadline = directorScene?.purpose?.trim()?.take(180)?.ifBlank { point } ?: point
            val visualElements = directorScene?.shots.orEmpty()
                .flatMap { it.visualElements }
                .map(String::trim).filter(String::isNotBlank).distinct().take(2)
            val visualSearchHints = directorScene?.let { scene ->
                (listOf(scene.title, scene.purpose) + scene.shots.flatMap { shot ->
                    listOf(shot.description) + shot.visualElements
                })
                    .map(String::trim)
                    .filter(String::isNotBlank)
                    .distinct()
                    .take(20)
            }.orEmpty()
            createScene(
                index = index,
                total = sceneCount,
                title = sceneTitle,
                headline = visualHeadline,
                topic = brief.topic.trim(),
                preset = brief.preset,
                dataPoints = brief.dataPoints,
                durationFrames = frames,
                palette = palette,
                opening = isOpening,
                closing = isClosing,
                fps = fps,
                directorVisualElements = visualElements,
            ).copy(visualSearchHints = visualSearchHints)
        }
        val savedBrief = ProductionBrief(
            topic = brief.topic.trim(),
            targetDurationSeconds = brief.durationSeconds,
            visualDirection = "${brief.preset.name.lowercase().replace('_', ' ')} · ${brief.style.name.lowercase()} motion graphics",
            factualResearchRequired = true,
            keyPoints = points,
        )
        val script = AutoMotionScriptComposer.compose(brief, scenes, fps)
        val beatBySceneId = script.narration.associateBy { it.sceneId }

        val storyboard = scenes.mapIndexed { sceneIndex, scene ->
            StoryboardScene(
                id = scene.id,
                title = scene.title,
                purpose = "Animated visual beat for ${brief.topic.trim()}",
                narrationBeatIds = listOfNotNull(beatBySceneId[scene.id]?.id),
                shots = listOf(
                    StoryboardShot(
                        description = "Animated typography, vector composition and subtle motion accents",
                        visualElements = listOf("Kinetic typography", "Procedural vector shapes", "Ambient particles") +
                            if (brief.dataPoints.isNotEmpty()) listOf("User-supplied data chart") else emptyList(),
                        cameraDirection = "Slow push-in with gentle lateral drift",
                        durationSeconds = scene.durationFrames.toFloat() / fps,
                        transitionToNext = if (sceneIndex == scenes.lastIndex) "End" else "Fade through black",
                    ),
                ),
            )
        }
        val savedPlan = (project.directorPlan ?: DirectorPlan(brief = savedBrief)).copy(
            brief = savedBrief,
            script = script,
            storyboard = storyboard,
            actions = emptyList(),
        )
        return project.copy(
            title = brief.topic.trim().take(80),
            durationFrames = totalFrames,
            framesPerSecond = fps,
            scenes = scenes,
            continuityProfile = null,
            renderPlan = null,
            directorPlan = savedPlan,
        )
    }

    /** Places downloaded, provenance-linked images into scenes whose actual headline matches. */
    fun attachAssets(project: StudioProject, assets: List<AssetRecord>): StudioProject {
        val images = assets.filter { asset ->
            asset.type == com.sarim.studio.model.AssetType.IMAGE &&
                isSafeAssetRelativePath(asset.relativePath) &&
                AutoMotionAssetPlanner.isAutoUsableOpenLicense(asset.licenseId, asset.provider)
        }
        val audit = mutableListOf<String>()
        assets.filterNot { it in images }.forEach { asset ->
            val reason = when {
                asset.type != com.sarim.studio.model.AssetType.IMAGE -> "not an image asset"
                !isSafeAssetRelativePath(asset.relativePath) -> "unsafe or invalid library path"
                else -> "licence is unknown or does not permit automatic reuse/adaptation"
            }
            audit += "Skipped asset '${asset.title}': $reason."
        }
        if (images.isEmpty()) {
            audit += if (assets.isEmpty()) "No external image assets were available; the production uses its procedural visual fallback."
                else "No candidate image passed the automatic asset safety and licence checks; procedural visuals were retained."
            return project.copy(productionAuditNotes = (project.productionAuditNotes + audit).distinct().takeLast(200))
        }

        // A visual asset is used at most once in a generated project. This prevents a small
        // catalogue from stamping the same picture onto every scene and keeps each placement
        // tied to a scene-specific headline rather than the repeated topic footer.
        val alreadyPlaced = project.scenes.flatMap { scene -> scene.images.map { it.assetId } }.toMutableSet()
        var remainingSlots = (6 - alreadyPlaced.size).coerceAtLeast(0)
        val scenes = project.scenes.map { scene ->
            if (remainingSlots == 0) return@map scene
            val headlineElements = scene.graphics.filter {
                it.kind == GraphicElementKind.TEXT && it.visible && it.y in 0.28f..0.58f
            }
            val headline = headlineElements.joinToString(" ") { it.text }
            val headlineTerms = motionTokens(headline)
            val sectionTerms = motionTokens(scene.title)
            val shotHintTerms = motionTokens(scene.visualSearchHints.joinToString(" "))
            val ranked = images.asSequence()
                .filter { it.id !in alreadyPlaced }
                .map { asset ->
                    val assetTerms = motionTokens(asset.title)
                    val headlineScore = headlineTerms.count { it in assetTerms }
                    val sectionScore = sectionTerms.count { it in assetTerms }
                    val shotCompositionScore = shotHintTerms.count { it in assetTerms } * 3
                    val targetAspectRatio = project.width.toFloat() / project.height.coerceAtLeast(1)
                    val visualScore = AutoMotionAssetPlanner.visualSuitabilityScore(
                        asset.imageWidth, asset.imageHeight, targetAspectRatio
                    )
                    asset to (headlineScore * 4 + sectionScore + shotCompositionScore + visualScore)
                }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .toList()
            val asset = ranked.firstOrNull()?.first ?: return@map scene
            alreadyPlaced += asset.id
            remainingSlots--

            // Keep the image card in the visual support area. Longer headlines and chart-heavy
            // scenes get a smaller, lower card; short headlines get a larger reference panel.
            val headlineLength = headline.trim().length
            val visibleTextCount = scene.graphics.count { it.kind == GraphicElementKind.TEXT && it.visible }
            val compact = headlineLength > 48 || visibleTextCount > 7
            val x = if (compact) 0.70f else 0.64f
            val y = if (compact) 0.48f else 0.34f
            val width = if (compact) 0.22f else 0.28f
            val height = if (compact) 0.25f else 0.36f
            val layer = StudioLayer(name = asset.title.take(36).ifBlank { "Reference image" }, kind = LayerKind.IMAGE)
            val image = SceneImage(
                assetId = asset.id,
                layerId = layer.id,
                textureRelativePath = asset.relativePath,
                x = x, y = y, width = width, height = height,
                startFrame = 0, endFrameExclusive = scene.durationFrames,
                startX = x + 0.025f, startY = y + 0.02f, endX = x, endY = y,
                startScale = 0.94f, endScale = 1f, opacity = 0.96f,
                fit = SceneImageFit.CONTAIN,
            )
            val track = TimelineTrack(
                name = "Image references",
                kind = TimelineTrackKind.IMAGE,
                clips = listOf(TimelineClip(
                    layerId = layer.id,
                    startFrame = 0,
                    durationFrames = scene.durationFrames,
                    assetId = asset.id,
                )),
            )
            scene.copy(
                layers = scene.layers + layer,
                images = scene.images + image,
                tracks = scene.tracks + track,
            )
        }
        val placedIds = scenes.flatMap { scene -> scene.images.map { it.assetId } }.toSet()
        images.filterNot { it.id in placedIds }.forEach { asset ->
            audit += "Candidate asset '${asset.title}' was not placed because no unused scene headline had a relevant visual-text match or placement slot."
        }
        if (placedIds.isEmpty()) audit += "No relevant licensed image matched the generated scene headlines; procedural visuals remain the fallback."
        return project.copy(
            scenes = scenes,
            productionAuditNotes = (project.productionAuditNotes + audit).distinct().takeLast(200),
        )
    }

    private fun isSafeAssetRelativePath(path: String): Boolean {
        if (path.isBlank() || path.length > 512 || path.startsWith('/') ||
            path.startsWith(92.toChar()) || path.contains(92.toChar()) || path.any { it.code == 0 }
        ) return false
        val segments = path.split('/')
        return segments.all { it.isNotBlank() && it != "." && it != ".." } &&
            !Regex("^[A-Za-z]:").containsMatchIn(path)
    }

    private fun motionTokens(value: String): Set<String> =
        value.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .map { token ->
                when {
                    token.length > 5 && token.endsWith("ies") -> token.dropLast(3) + "y"
                    token.length > 5 && token.endsWith("ae") -> token.dropLast(1)
                    token.length > 4 && token.endsWith("s") -> token.dropLast(1)
                    else -> token
                }
            }.toSet()

    private fun createScene(
        index: Int,
        total: Int,
        title: String,
        headline: String,
        topic: String,
        preset: AutoMotionPreset,
        dataPoints: List<AutoMotionDataPoint>,
        durationFrames: Int,
        palette: Palette,
        opening: Boolean,
        closing: Boolean,
        fps: Int,
        directorVisualElements: List<String> = emptyList(),
    ): StudioScene {
        val durationSeconds = durationFrames.toFloat() / fps
        val elements = mutableListOf<GraphicElement>()
        fun shape(kind: GraphicElementKind, x: Float, y: Float, w: Float, h: Float, color: Int,
                  fromX: Float = x, fromY: Float = y, delay: Float = 0f, seconds: Float = 0.9f,
                  filled: Boolean = true, radius: Float = 0.02f) {
            elements += GraphicElement(
                kind = kind, x = x, y = y, width = w, height = h,
                startX = fromX, startY = fromY, endX = x, endY = y,
                startSeconds = delay, durationSeconds = seconds,
                startAlpha = if (seconds <= 0.01f) 1f else 0f, endAlpha = 1f, colorArgb = color,
                filled = filled, cornerRadius = radius, easing = "easeOut",
            )
        }
        fun text(value: String, x: Float, y: Float, size: Float, color: Int, delay: Float = 0.25f) {
            val lines = wrap(value, 26, 3)
            lines.forEachIndexed { line, part ->
                elements += GraphicElement(
                    kind = GraphicElementKind.TEXT, x = x, y = y + line * size * 1.35f,
                    startX = x, startY = y + line * size * 1.35f + 0.025f,
                    endX = x, endY = y + line * size * 1.35f,
                    startSeconds = delay + line * 0.12f, durationSeconds = 0.75f,
                    startAlpha = 0f, endAlpha = 1f, colorArgb = color,
                    text = part, textSize = size, easing = "easeOut",
                )
            }
        }

        shape(GraphicElementKind.RECTANGLE, 0f, 0f, 1f, 1f, palette.background, seconds = 0.01f)
        shape(GraphicElementKind.RECTANGLE, 0.055f, 0.12f, 0.012f, 0.76f, palette.accent, fromX = 0.055f, fromY = 0.2f, delay = 0.05f, seconds = 0.8f)
        shape(GraphicElementKind.ELLIPSE, 0.78f, 0.12f, 0.38f, 0.38f, palette.accent2, fromX = 0.9f, fromY = 0.2f, delay = 0.12f, seconds = 1.2f)
        shape(GraphicElementKind.ELLIPSE, 0.86f, 0.22f, 0.22f, 0.22f, palette.background, fromX = 0.94f, fromY = 0.25f, delay = 0.2f, seconds = 1.0f)
        val sectionLabel = when (preset) {
            AutoMotionPreset.EXPLAINER -> if (opening) "MOTION STORY / INTRO" else if (closing) "END NOTE" else "IDEA ${index.toString().padStart(2, '0')}"
            AutoMotionPreset.SOCIAL_PROMO -> if (opening) "THE HOOK" else if (closing) "YOUR NEXT STEP" else "WHY IT MATTERS"
            AutoMotionPreset.INFOGRAPHIC -> if (opening) "VISUAL OVERVIEW" else if (closing) "KEY TAKEAWAYS" else "INFOGRAPHIC BEAT"
            AutoMotionPreset.KINETIC_TYPE -> if (opening) "TYPE / OPEN" else if (closing) "TYPE / CLOSE" else "TYPOGRAPHY STUDY"
        }
        text("$sectionLabel  /  ${(total - 2).coerceAtLeast(1)}",
            0.105f, 0.19f, 0.018f, palette.accent, 0.18f)
        val headlineSize = if (opening) 0.052f else 0.044f
        text(headline, 0.105f, 0.34f, headlineSize, palette.foreground, 0.35f)
        text(if (opening) "A visual exploration" else if (closing) "Remember the question. Keep exploring." else topic,
            0.105f, 0.70f, 0.021f, palette.muted, 0.8f)
        // Translate director visual cues into editable vector diagrams rather than
        // displaying them as tiny captions. These primitives remain fully editable.
        val visualDirection = directorVisualElements.joinToString(" ").lowercase()
        when {
            (
                listOf("branch", "path", "split").any { visualDirection.contains(it) } ||
                    (visualDirection.contains("alternative") &&
                        listOf("compare", "comparison", "versus").none { visualDirection.contains(it) })
                ) -> {
                shape(GraphicElementKind.LINE, 0.62f, 0.36f, 0.13f, 0f, palette.muted,
                    delay = 0.42f, seconds = 0.7f, filled = false)
                shape(GraphicElementKind.LINE, 0.62f, 0.36f, 0.13f, 0.12f, palette.muted,
                    delay = 0.48f, seconds = 0.7f, filled = false)
                shape(GraphicElementKind.LINE, 0.62f, 0.36f, 0.13f, 0.24f, palette.muted,
                    delay = 0.54f, seconds = 0.7f, filled = false)
                shape(GraphicElementKind.ELLIPSE, 0.59f, 0.335f, 0.055f, 0.055f, palette.accent)
                listOf(0.335f, 0.455f, 0.575f).forEachIndexed { node, y ->
                    shape(GraphicElementKind.ELLIPSE, 0.74f, y, 0.055f, 0.055f,
                        if (node == 1) palette.accent2 else palette.accent)
                }
            }
            listOf("orbit", "planet", "electron", "satellite", "atomic").any { visualDirection.contains(it) } -> {
                shape(GraphicElementKind.ELLIPSE, 0.60f, 0.37f, 0.29f, 0.24f, palette.accent,
                    delay = 0.35f, seconds = 0.8f, filled = false)
                shape(GraphicElementKind.ELLIPSE, 0.64f, 0.405f, 0.21f, 0.17f, palette.muted,
                    delay = 0.45f, seconds = 0.8f, filled = false)
                shape(GraphicElementKind.ELLIPSE, 0.715f, 0.465f, 0.055f, 0.055f, palette.accent2)
                shape(GraphicElementKind.ELLIPSE, 0.82f, 0.39f, 0.035f, 0.035f, palette.accent)
            }
            listOf("timeline", "sequence", "history", "process").any { visualDirection.contains(it) } -> {
                shape(GraphicElementKind.LINE, 0.60f, 0.51f, 0.29f, 0f, palette.muted,
                    delay = 0.35f, seconds = 0.8f, filled = false)
                listOf(0.60f, 0.72f, 0.86f).forEachIndexed { node, x ->
                    shape(GraphicElementKind.ELLIPSE, x, 0.485f, 0.05f, 0.05f,
                        if (node == 1) palette.accent2 else palette.accent)
                }
            }
            listOf("compare", "versus", "comparison", "difference").any { visualDirection.contains(it) } -> {
                shape(GraphicElementKind.ROUNDED_RECTANGLE, 0.59f, 0.39f, 0.13f, 0.23f,
                    palette.accent, delay = 0.35f, seconds = 0.7f, radius = 0.018f)
                shape(GraphicElementKind.ROUNDED_RECTANGLE, 0.77f, 0.39f, 0.13f, 0.23f,
                    palette.accent2, delay = 0.45f, seconds = 0.7f, radius = 0.018f)
                shape(GraphicElementKind.LINE, 0.62f, 0.49f, 0.07f, 0f, palette.background, filled = false)
                shape(GraphicElementKind.LINE, 0.80f, 0.49f, 0.07f, 0f, palette.background, filled = false)
            }
            listOf("chart", "probability", "data", "amplitude", "statistics").any { visualDirection.contains(it) } -> {
                listOf(0.10f, 0.18f, 0.25f, 0.15f).forEachIndexed { bar, height ->
                    shape(GraphicElementKind.ROUNDED_RECTANGLE, 0.60f + bar * 0.075f,
                        0.62f - height, 0.045f, height, if (bar == 2) palette.accent2 else palette.accent,
                        fromY = 0.62f, delay = 0.35f + bar * 0.08f, seconds = 0.65f, radius = 0.008f)
                }
            }
            directorVisualElements.isNotEmpty() -> {
                shape(GraphicElementKind.LINE, 0.61f, 0.50f, 0.26f, 0f, palette.muted,
                    delay = 0.4f, seconds = 0.7f, filled = false)
                listOf(0.61f, 0.72f, 0.83f).forEachIndexed { node, x ->
                    shape(GraphicElementKind.ELLIPSE, x, 0.475f, 0.05f, 0.05f,
                        if (node == 1) palette.accent2 else palette.accent)
                }
            }
        }
        shape(GraphicElementKind.RECTANGLE, 0.105f, 0.82f, 0.34f, 0.006f, palette.accent, fromX = 0.105f, fromY = 0.82f, delay = 0.55f, seconds = 1.1f)
        shape(GraphicElementKind.LINE, 0.105f, 0.91f, 0.78f, 0f, palette.muted, delay = 0.1f, seconds = 0.01f, filled = false)
        shape(GraphicElementKind.LINE, 0.105f, 0.91f, 0.78f * (index + 1).toFloat() / total, 0f,
            palette.accent, delay = 0.6f, seconds = 0.9f, filled = false)
        text("${(index + 1).toString().padStart(2, '0')} / ${total.toString().padStart(2, '0')}",
            0.79f, 0.86f, 0.014f, palette.muted, 0.65f)
        when (preset) {
            AutoMotionPreset.SOCIAL_PROMO -> {
                shape(GraphicElementKind.ROUNDED_RECTANGLE, 0.58f, 0.42f, 0.30f, 0.16f,
                    palette.accent, delay = 0.42f, seconds = 0.75f, radius = 0.035f)
                text(if (closing) "EXPLORE MORE" else "DISCOVER", 0.62f, 0.49f, 0.018f,
                    palette.background, 0.72f)
            }
            AutoMotionPreset.KINETIC_TYPE -> {
                text(headline.uppercase(), 0.56f, 0.43f, 0.034f, palette.accent, 0.48f)
                shape(GraphicElementKind.LINE, 0.56f, 0.68f, 0.30f, 0f,
                    palette.accent2, delay = 0.68f, seconds = 1.0f, filled = false)
            }
            AutoMotionPreset.INFOGRAPHIC -> {
                if (dataPoints.isNotEmpty()) {
                    val maxValue = dataPoints.maxOf { it.value }.coerceAtLeast(0.001f)
                    text("DATA / INPUT", 0.58f, 0.34f, 0.014f, palette.muted, 0.32f)
                    dataPoints.forEachIndexed { bar, point ->
                        val y = 0.405f + bar * 0.055f
                        val ratio = (point.value / maxValue).coerceIn(0f, 1f)
                        text(point.label, 0.58f, y - 0.018f, 0.012f, palette.foreground, 0.42f + bar * 0.08f)
                        shape(GraphicElementKind.ROUNDED_RECTANGLE, 0.68f, y, 0.20f, 0.018f,
                            palette.muted, delay = 0.35f + bar * 0.08f, seconds = 0.01f, radius = 0.009f)
                        shape(GraphicElementKind.ROUNDED_RECTANGLE, 0.68f, y, 0.20f * ratio.coerceAtLeast(0.025f),
                            0.018f, if (bar % 2 == 0) palette.accent else palette.accent2,
                            fromX = 0.62f, fromY = y, delay = 0.5f + bar * 0.09f, seconds = 0.8f, radius = 0.009f)
                        text("%.1f".format(point.value), 0.89f, y - 0.018f, 0.012f, palette.foreground, 0.55f + bar * 0.08f)
                    }
                } else {
                    for (bar in 0..3) {
                        shape(GraphicElementKind.ROUNDED_RECTANGLE, 0.60f, 0.40f + bar * 0.065f,
                            0.16f + bar * 0.045f, 0.025f,
                            if (bar % 2 == 0) palette.accent else palette.accent2,
                            delay = 0.35f + bar * 0.12f, seconds = 0.7f, radius = 0.012f)
                    }
                }
            }
            AutoMotionPreset.EXPLAINER -> Unit
        }
        // Explainer layouts rotate; specialized formats keep their own compositions.
        if (preset == AutoMotionPreset.EXPLAINER ||
            (preset == AutoMotionPreset.INFOGRAPHIC && dataPoints.isEmpty())
        ) {
            when (index % 6) {
                1 -> {
                    shape(GraphicElementKind.ROUNDED_RECTANGLE, 0.58f, 0.43f, 0.25f, 0.18f, palette.accent2, delay = 0.45f, seconds = 0.8f)
                    shape(GraphicElementKind.LINE, 0.45f, 0.52f, 0.13f, 0f, palette.foreground, delay = 0.6f, seconds = 0.7f, filled = false)
                    text("CORE IDEA", 0.61f, 0.52f, 0.016f, palette.background, 0.72f)
                }
                2 -> {
                    for (dot in 0..4) {
                        shape(GraphicElementKind.ELLIPSE, 0.58f + dot * 0.065f, 0.47f, 0.035f, 0.035f,
                            if (dot % 2 == 0) palette.accent else palette.accent2, delay = 0.35f + dot * 0.09f)
                    }
                    shape(GraphicElementKind.LINE, 0.59f, 0.57f, 0.28f, 0f, palette.muted, delay = 0.65f, filled = false)
                    text("A", 0.585f, 0.53f, 0.014f, palette.foreground, 0.82f)
                    text("B", 0.715f, 0.53f, 0.014f, palette.foreground, 0.9f)
                    text("C", 0.845f, 0.53f, 0.014f, palette.foreground, 0.98f)
                }
                3 -> {
                    shape(GraphicElementKind.RECTANGLE, 0.61f, 0.40f, 0.20f, 0.24f, palette.accent2, delay = 0.4f)
                    shape(GraphicElementKind.RECTANGLE, 0.66f, 0.45f, 0.20f, 0.24f, palette.accent, delay = 0.6f)
                    text("LAYER", 0.68f, 0.57f, 0.017f, palette.background, 0.78f)
                }
                4 -> {
                    shape(GraphicElementKind.ROUNDED_RECTANGLE, 0.56f, 0.40f, 0.15f, 0.23f, palette.accent, delay = 0.4f)
                    shape(GraphicElementKind.ROUNDED_RECTANGLE, 0.74f, 0.40f, 0.15f, 0.23f, palette.accent2, delay = 0.58f)
                    text("A", 0.625f, 0.53f, 0.03f, palette.background, 0.72f)
                    text("B", 0.805f, 0.53f, 0.03f, palette.background, 0.88f)
                }
                5 -> {
                    shape(GraphicElementKind.LINE, 0.58f, 0.53f, 0.29f, 0f, palette.muted, delay = 0.35f, filled = false)
                    for (node in 0..2) {
                        shape(GraphicElementKind.ELLIPSE, 0.57f + node * 0.13f, 0.48f, 0.09f, 0.09f,
                            if (node == 1) palette.accent2 else palette.accent, delay = 0.45f + node * 0.16f)
                    }
                    text("START", 0.55f, 0.64f, 0.012f, palette.foreground, 0.72f)
                    text("NEXT", 0.69f, 0.64f, 0.012f, palette.foreground, 0.88f)
                    text("END", 0.82f, 0.64f, 0.012f, palette.foreground, 1.04f)
                }
                else -> {
                    shape(GraphicElementKind.ELLIPSE, 0.65f, 0.40f, 0.20f, 0.20f, palette.accent, delay = 0.4f)
                    shape(GraphicElementKind.ELLIPSE, 0.70f, 0.45f, 0.10f, 0.10f, palette.background, delay = 0.55f)
                    text("FOCUS", 0.63f, 0.68f, 0.016f, palette.foreground, 0.82f)
                }
            }
        }
        // Keep visual movement alive throughout each scene instead of front-loading every entrance.
        elements += AutoMotionChoreography.ambientAccents(
            durationSeconds = durationSeconds,
            primaryColor = palette.accent,
            secondaryColor = palette.accent2,
            phase = index,
        )
        val fadeDuration = minOf(0.45f, durationSeconds * 0.12f).coerceAtLeast(0.12f)
        elements += GraphicElement(
            kind = GraphicElementKind.RECTANGLE,
            x = 0f, y = 0f, width = 1f, height = 1f,
            startX = 0f, startY = 0f, endX = 0f, endY = 0f,
            startSeconds = 0f, durationSeconds = fadeDuration,
            startAlpha = 1f, endAlpha = 0f, colorArgb = 0xFF000000.toInt(),
        )
        elements += GraphicElement(
            kind = GraphicElementKind.RECTANGLE,
            x = 0f, y = 0f, width = 1f, height = 1f,
            startX = 0f, startY = 0f, endX = 0f, endY = 0f,
            startSeconds = (durationSeconds - fadeDuration).coerceAtLeast(fadeDuration),
            durationSeconds = fadeDuration,
            startAlpha = 0f, endAlpha = 1f, colorArgb = 0xFF000000.toInt(),
        )
        val layer = StudioLayer(name = "Auto Motion Graphics", kind = LayerKind.VECTOR)
        val track = TimelineTrack(
            name = "Graphics",
            kind = TimelineTrackKind.VECTOR,
            clips = listOf(TimelineClip(layerId = layer.id, startFrame = 0,
                durationFrames = durationFrames)),
        )
        return StudioScene(
            title = title,
            durationFrames = durationFrames,
            layers = listOf(layer),
            graphics = elements,
            particleEmitters = listOf(
                ParticleEmitter(
                    name = "Ambient accent particles",
                    x = 0.92f, y = 0.82f, startSeconds = 0f,
                    durationSeconds = durationSeconds.coerceAtMost(12f),
                    emissionRate = 7f, lifetimeSeconds = 2.2f, speed = 0.018f,
                    angleDegrees = -105f, spreadDegrees = 42f, gravity = -0.004f,
                    particleSize = 0.006f, sizeVariation = 0.35f,
                    colorArgb = palette.accent2, seed = 4151 + index * 37,
                ),
            ),
            camera = SceneCamera(
                keyframes = listOf(
                    CameraKeyframe(frame = 0, zoom = 1f, offsetX = 0f, offsetY = 0f),
                    CameraKeyframe(
                        frame = (durationFrames - 1).coerceAtLeast(0),
                        zoom = 1.055f,
                        offsetX = if (index % 2 == 0) -0.012f else 0.012f,
                        offsetY = 0.006f,
                    ),
                ),
            ),
            tracks = listOf(track),
        )
    }

    private fun wrap(value: String, maxChars: Int, maxLines: Int): List<String> {
        val rawWords = value.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        if (rawWords.isEmpty()) return listOf(" ")
        val words = rawWords.flatMap { word ->
            if (word.length <= maxChars) listOf(word)
            else {
                val chunks = word.chunked((maxChars - 1).coerceAtLeast(1))
                chunks.mapIndexed { index, part -> if (index < chunks.lastIndex) "$part-" else part }
            }
        }
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (candidate.length > maxChars && current.isNotEmpty()) {
                lines += current
                current = word
            } else current = candidate
            if (lines.size == maxLines) break
        }
        if (lines.size < maxLines && current.isNotEmpty()) lines += current
        if (lines.size == maxLines && words.joinToString(" ").length > lines.joinToString(" ").length) {
            lines[maxLines - 1] = lines.last().take((maxChars - 1).coerceAtLeast(1)) + "…"
        }
        return lines
    }

    private fun palette(style: AutoMotionStyle) = when (style) {
        AutoMotionStyle.MIDNIGHT -> Palette(0xFF0B1020.toInt(), 0xFFF5F7FF.toInt(), 0xFF9BA8C7.toInt(), 0xFF8B7CFF.toInt(), 0xFF3ED6C6.toInt())
        AutoMotionStyle.NEON -> Palette(0xFF09090F.toInt(), 0xFFFFFFFF.toInt(), 0xFFB4B4C8.toInt(), 0xFFFF4FD8.toInt(), 0xFF36E6FF.toInt())
        AutoMotionStyle.EDITORIAL -> Palette(0xFFF3EFE7.toInt(), 0xFF202020.toInt(), 0xFF68645E.toInt(), 0xFFDE5A36.toInt(), 0xFF345B73.toInt())
        AutoMotionStyle.SCIENCE -> Palette(0xFF071B2B.toInt(), 0xFFE9F7FF.toInt(), 0xFF9CC5D8.toInt(), 0xFF55D7FF.toInt(), 0xFF7D8BFF.toInt())
    }
}
