package com.sarim.studio.editor

import com.sarim.studio.model.ClipColorGrade
import com.sarim.studio.model.ClipMaskShape
import com.sarim.studio.model.ClipTransition
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TextAlignment
import com.sarim.studio.model.TextAnimationPreset
import com.sarim.studio.model.TextStyleSettings
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import java.util.UUID

enum class CreativeAssetCategory(val label: String) {
    TRANSITIONS("Transitions"),
    COLOR_GRADING("Color & Filters"),
    MOTION_FX("Motion FX"),
    TITLES("Titles & Captions"),
    OVERLAYS("Overlays & BG"),
    MASKS_PIP("Masks & PiP"),
}

data class CreativePresetItem(
    val id: String,
    val category: CreativeAssetCategory,
    val title: String,
    val subtitle: String,
    val accentHex: Long,
)

/**
 * Built-in original Creative Asset Library.
 * Every entry performs a real, persistent, undoable TimelineEditor / scene modification —
 * zero placeholder or decorative-only catalog entries.
 */
object CreativeAssetLibrary {
    val allItems: List<CreativePresetItem> = listOf(
        // Transitions (7)
        CreativePresetItem("tr_none", CreativeAssetCategory.TRANSITIONS, "None (Hard Cut)", "Clean instant cut", 0xFF6B6B80),
        CreativePresetItem("tr_dissolve", CreativeAssetCategory.TRANSITIONS, "Cross Dissolve", "0.5s smooth alpha blend", 0xFF4F91D8),
        CreativePresetItem("tr_fade_black", CreativeAssetCategory.TRANSITIONS, "Fade From Black", "0.6s dramatic fade-in", 0xFF3E4A6B),
        CreativePresetItem("tr_wipe_left", CreativeAssetCategory.TRANSITIONS, "Wipe Left", "0.5s directional reveal", 0xFF4EAA91),
        CreativePresetItem("tr_wipe_right", CreativeAssetCategory.TRANSITIONS, "Wipe Right", "0.5s reverse reveal", 0xFF3F8E7B),
        CreativePresetItem("tr_slide_left", CreativeAssetCategory.TRANSITIONS, "Slide In", "0.5s horizontal push", 0xFF9A7BD0),
        CreativePresetItem("tr_zoom", CreativeAssetCategory.TRANSITIONS, "Zoom Dissolve", "0.5s dynamic zoom blend", 0xFFE05A52),

        // Color Grading & Filters (8)
        CreativePresetItem("cg_none", CreativeAssetCategory.COLOR_GRADING, "Original", "Reset color grading", 0xFF6B6B80),
        CreativePresetItem("cg_cinematic", CreativeAssetCategory.COLOR_GRADING, "Cinematic", "Filmic contrast & warm tone", 0xFFD98A3E),
        CreativePresetItem("cg_vivid", CreativeAssetCategory.COLOR_GRADING, "Vivid Pop", "Punchy saturation & contrast", 0xFFE05A52),
        CreativePresetItem("cg_warm", CreativeAssetCategory.COLOR_GRADING, "Warm Sunset", "Golden warmth + rich color", 0xFFE6A145),
        CreativePresetItem("cg_cool", CreativeAssetCategory.COLOR_GRADING, "Cool Teal", "Crisp cool documentary look", 0xFF3BA8B8),
        CreativePresetItem("cg_noir", CreativeAssetCategory.COLOR_GRADING, "Film Noir", "High-contrast monochrome", 0xFF4A4A58),
        CreativePresetItem("cg_high_contrast", CreativeAssetCategory.COLOR_GRADING, "Bold Contrast", "Deep shadows & bright highs", 0xFF7B61FF),
        CreativePresetItem("cg_soft", CreativeAssetCategory.COLOR_GRADING, "Soft Pastel", "Lifted brightness & gentle sat", 0xFFC47E9A),

        // Motion & Camera FX (7)
        CreativePresetItem("fx_fade_in", CreativeAssetCategory.MOTION_FX, "Fade In", "Smooth opacity entrance", 0xFF4F91D8),
        CreativePresetItem("fx_fade_out", CreativeAssetCategory.MOTION_FX, "Fade Out", "Smooth opacity exit", 0xFF3E4A6B),
        CreativePresetItem("fx_zoom_in", CreativeAssetCategory.MOTION_FX, "Ken Burns Zoom In", "Slow cinematic push-in", 0xFFE05A52),
        CreativePresetItem("fx_zoom_out", CreativeAssetCategory.MOTION_FX, "Ken Burns Zoom Out", "Slow cinematic pull-out", 0xFFD98A3E),
        CreativePresetItem("fx_pan_lr", CreativeAssetCategory.MOTION_FX, "Pan Left → Right", "Smooth horizontal camera pan", 0xFF4EAA91),
        CreativePresetItem("fx_pan_rl", CreativeAssetCategory.MOTION_FX, "Pan Right → Left", "Reverse horizontal pan", 0xFF3F8E7B),
        CreativePresetItem("fx_rotate_in", CreativeAssetCategory.MOTION_FX, "Rotate Reveal", "Subtle kinetic angle settle", 0xFF9A7BD0),

        // Titles, Lower Thirds & Captions (6)
        CreativePresetItem("txt_lower_third", CreativeAssetCategory.TITLES, "Lower Third Bar", "Animated dark pill lower third", 0xFF2B4C7E),
        CreativePresetItem("txt_minimal_title", CreativeAssetCategory.TITLES, "Center Title Card", "Bold pop-in headline", 0xFF9A7BD0),
        CreativePresetItem("txt_typewriter", CreativeAssetCategory.TITLES, "Typewriter Callout", "Monospace typewriter reveal", 0xFF4EAA91),
        CreativePresetItem("txt_bold_caption", CreativeAssetCategory.TITLES, "Bold Yellow Caption", "High-contrast subtitle bar", 0xFFD9A438),
        CreativePresetItem("txt_clean_sub", CreativeAssetCategory.TITLES, "Clean White Subtitle", "Minimal outlined subtitle", 0xFF5A5A70),
        CreativePresetItem("txt_chapter", CreativeAssetCategory.TITLES, "Chapter Intro", "Serif editorial chapter card", 0xFFB55D7E),

        // Overlays, Shapes & Backgrounds (6)
        CreativePresetItem("ov_letterbox", CreativeAssetCategory.OVERLAYS, "Cinematic Letterbox", "Top & bottom 2.39:1 bars", 0xFF22222E),
        CreativePresetItem("ov_callout_box", CreativeAssetCategory.OVERLAYS, "Accent Callout Frame", "Rounded highlight border box", 0xFF4F91D8),
        CreativePresetItem("ov_accent_badge", CreativeAssetCategory.OVERLAYS, "Corner Accent Pill", "Semi-transparent info card", 0xFF9A7BD0),
        CreativePresetItem("ov_bg_midnight", CreativeAssetCategory.OVERLAYS, "Midnight Backdrop", "Deep studio dark background", 0xFF1A1E36),
        CreativePresetItem("ov_bg_space", CreativeAssetCategory.OVERLAYS, "Deep Space Backdrop", "Cosmic navy backdrop panel", 0xFF10182C),
        CreativePresetItem("ov_bg_warm", CreativeAssetCategory.OVERLAYS, "Editorial Warm BG", "Warm charcoal documentary BG", 0xFF2B2320),

        // Masks & PiP Templates (6)
        CreativePresetItem("mp_full", CreativeAssetCategory.MASKS_PIP, "Fullscreen Reset", "Reset PiP & mask to full frame", 0xFF6B6B80),
        CreativePresetItem("mp_pip_tr", CreativeAssetCategory.MASKS_PIP, "PiP Top-Right", "Rounded corner top-right PiP", 0xFF4F91D8),
        CreativePresetItem("mp_pip_br", CreativeAssetCategory.MASKS_PIP, "PiP Bottom-Right", "Rounded corner bottom-right PiP", 0xFF4EAA91),
        CreativePresetItem("mp_pip_tl", CreativeAssetCategory.MASKS_PIP, "PiP Top-Left", "Rounded corner top-left PiP", 0xFF9A7BD0),
        CreativePresetItem("mp_circle", CreativeAssetCategory.MASKS_PIP, "Circle Reaction Cam", "Circular masked PiP bottom-left", 0xFFE05A52),
        CreativePresetItem("mp_ellipse", CreativeAssetCategory.MASKS_PIP, "Spotlight Ellipse", "Centered oval portrait mask", 0xFFD98A3E),

        // Built-in Lottie Vector Stickers (3)
        CreativePresetItem("lot_pulse", CreativeAssetCategory.OVERLAYS, "Lottie Pulse Ring", "Animated vector target ring", 0xFF83D9C4),
        CreativePresetItem("lot_orbit", CreativeAssetCategory.OVERLAYS, "Lottie Orbit Dot", "Animated orbital vector badge", 0xFF7B61FF),
        CreativePresetItem("lot_spark", CreativeAssetCategory.OVERLAYS, "Lottie Glow Dot", "Breathing accent vector dot", 0xFFFFC66D),
    )

    fun itemsIn(category: CreativeAssetCategory): List<CreativePresetItem> =
        allItems.filter { it.category == category }

    /**
     * Applies any built-in Creative Asset Library item to the active scene (and selected clip when applicable).
     * Returns updated scene + human-readable status message.
     */
    fun applyItem(
        scene: StudioScene,
        itemId: String,
        selectedTrackId: String?,
        selectedClipId: String?,
        currentFrame: Int,
        fps: Int,
        customText: String = "",
    ): Pair<StudioScene, String> {
        val safeFps = fps.coerceAtLeast(1)
        val hasClip = selectedTrackId != null && selectedClipId != null &&
            scene.tracks.any { it.id == selectedTrackId && !it.locked && it.clips.any { c -> c.id == selectedClipId } }

        fun requireClip(): Pair<String, String>? =
            if (hasClip) selectedTrackId!! to selectedClipId!! else null

        // Transitions
        val transitionMap = mapOf(
            "tr_none" to ClipTransition(ClipTransitionType.NONE, 0),
            "tr_dissolve" to ClipTransition(ClipTransitionType.CROSS_DISSOLVE, (safeFps * 0.5f).toInt().coerceAtLeast(6)),
            "tr_fade_black" to ClipTransition(ClipTransitionType.FADE_BLACK, (safeFps * 0.6f).toInt().coerceAtLeast(8)),
            "tr_wipe_left" to ClipTransition(ClipTransitionType.WIPE_LEFT, (safeFps * 0.5f).toInt().coerceAtLeast(6)),
            "tr_wipe_right" to ClipTransition(ClipTransitionType.WIPE_RIGHT, (safeFps * 0.5f).toInt().coerceAtLeast(6)),
            "tr_slide_left" to ClipTransition(ClipTransitionType.SLIDE_LEFT, (safeFps * 0.5f).toInt().coerceAtLeast(6)),
            "tr_zoom" to ClipTransition(ClipTransitionType.ZOOM_DISSOLVE, (safeFps * 0.5f).toInt().coerceAtLeast(6)),
        )
        transitionMap[itemId]?.let { tr ->
            val (tId, cId) = requireClip() ?: return scene to "Select a clip on the timeline first to apply a transition."
            return TimelineEditor.setClipTransitionIn(scene, tId, cId, tr) to "Applied ${tr.type.name.replace('_', ' ')} transition."
        }

        // Color grading
        val gradeMap = mapOf(
            "cg_none" to ClipColorGrade(preset = "NONE"),
            "cg_cinematic" to ClipColorGrade(preset = "CINEMATIC"),
            "cg_vivid" to ClipColorGrade(preset = "VIVID"),
            "cg_warm" to ClipColorGrade(preset = "WARM"),
            "cg_cool" to ClipColorGrade(preset = "COOL"),
            "cg_noir" to ClipColorGrade(preset = "NOIR"),
            "cg_high_contrast" to ClipColorGrade(contrast = 1.38f, saturation = 1.15f, preset = "NONE"),
            "cg_soft" to ClipColorGrade(brightness = 0.08f, contrast = 0.9f, saturation = 0.82f, preset = "NONE"),
        )
        gradeMap[itemId]?.let { grade ->
            val (tId, cId) = requireClip() ?: return scene to "Select a clip on the timeline first to apply color grading."
            return TimelineEditor.setClipColorGrade(scene, tId, cId, grade) to "Applied color grade (${allItems.first { it.id == itemId }.title})."
        }

        // Motion FX
        val motionMap = mapOf(
            "fx_fade_in" to MotionPreset.FADE_IN,
            "fx_fade_out" to MotionPreset.FADE_OUT,
            "fx_zoom_in" to MotionPreset.ZOOM_IN,
            "fx_zoom_out" to MotionPreset.ZOOM_OUT,
            "fx_pan_lr" to MotionPreset.PAN_LEFT_TO_RIGHT,
            "fx_pan_rl" to MotionPreset.PAN_RIGHT_TO_LEFT,
            "fx_rotate_in" to MotionPreset.ROTATE_IN,
        )
        motionMap[itemId]?.let { preset ->
            val (tId, cId) = requireClip() ?: return scene to "Select a clip on the timeline first to apply motion FX."
            return TimelineEditor.applyMotionPreset(scene, tId, cId, preset) to "Applied ${preset.name.replace('_', ' ')} motion keyframes."
        }

        // Masks & PiP
        if (itemId.startsWith("mp_")) {
            val (tId, cId) = requireClip() ?: return scene to "Select a clip on the timeline first to apply a mask/PiP template."
            var updated = scene
            when (itemId) {
                "mp_full" -> {
                    updated = TimelineEditor.applyPipPreset(updated, tId, cId, PipPreset.FULLSCREEN)
                    updated = TimelineEditor.setClipMask(updated, tId, cId, ClipMaskShape.NONE)
                }
                "mp_pip_tr" -> {
                    updated = TimelineEditor.applyPipPreset(updated, tId, cId, PipPreset.TOP_RIGHT)
                    updated = TimelineEditor.setClipMask(updated, tId, cId, ClipMaskShape.ROUNDED_RECT)
                }
                "mp_pip_br" -> {
                    updated = TimelineEditor.applyPipPreset(updated, tId, cId, PipPreset.BOTTOM_RIGHT)
                    updated = TimelineEditor.setClipMask(updated, tId, cId, ClipMaskShape.ROUNDED_RECT)
                }
                "mp_pip_tl" -> {
                    updated = TimelineEditor.applyPipPreset(updated, tId, cId, PipPreset.TOP_LEFT)
                    updated = TimelineEditor.setClipMask(updated, tId, cId, ClipMaskShape.ROUNDED_RECT)
                }
                "mp_circle" -> {
                    updated = TimelineEditor.applyPipPreset(updated, tId, cId, PipPreset.BOTTOM_LEFT)
                    updated = TimelineEditor.setClipMask(updated, tId, cId, ClipMaskShape.CIRCLE)
                }
                "mp_ellipse" -> {
                    updated = TimelineEditor.applyPipPreset(updated, tId, cId, PipPreset.CENTER_SMALL)
                    updated = TimelineEditor.setClipMask(updated, tId, cId, ClipMaskShape.ELLIPSE)
                }
            }
            return updated to "Applied ${allItems.first { it.id == itemId }.title}."
        }

        // Titles & Captions (adds a real styled text clip at currentFrame)
        if (itemId.startsWith("txt_")) {
            var next = scene
            val layer = next.layers.firstOrNull { it.kind == LayerKind.TEXT }
                ?: StudioLayer(name = "Titles", kind = LayerKind.TEXT).also { next = TimelineEditor.addLayer(next, it) }
            val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
                ?: TimelineTrack(name = "Titles", kind = TimelineTrackKind.TEXT).also { next = TimelineEditor.addTrack(next, it) }
            val label = customText.trim().ifBlank {
                when (itemId) {
                    "txt_lower_third" -> "Speaker · Topic Title"
                    "txt_minimal_title" -> "MAIN TITLE"
                    "txt_typewriter" -> "OBSERVATION LOG // 01"
                    "txt_bold_caption" -> "Editable subtitle caption"
                    "txt_clean_sub" -> "Clean subtitle line"
                    else -> "Chapter One"
                }
            }
            val dur = safeFps * 4
            next = when (itemId) {
                "txt_lower_third" -> TimelineEditor.addLowerThird(next, track.id, layer.id, label, currentFrame, dur)
                "txt_bold_caption" -> TimelineEditor.addCaption(next, track.id, layer.id, label, currentFrame, dur)
                "txt_minimal_title" -> TimelineEditor.addStyledTextClip(
                    next, track.id, layer.id, label, currentFrame, dur,
                    x = 0.5f, y = 0.44f, textSize = 0.085f, colorArgb = 0xFFFFFFFF.toInt(),
                    style = TextStyleSettings(bold = true, alignment = TextAlignment.CENTER, shadowEnabled = true, animation = TextAnimationPreset.POP_IN),
                )
                "txt_typewriter" -> TimelineEditor.addStyledTextClip(
                    next, track.id, layer.id, label, currentFrame, dur,
                    x = 0.08f, y = 0.22f, textSize = 0.048f, colorArgb = 0xFF83D9C4.toInt(),
                    style = TextStyleSettings(fontFamily = "MONO", bold = true, backgroundColorArgb = 0xCC111622.toInt(), animation = TextAnimationPreset.TYPEWRITER),
                )
                "txt_clean_sub" -> TimelineEditor.addStyledTextClip(
                    next, track.id, layer.id, label, currentFrame, dur,
                    x = 0.5f, y = 0.87f, textSize = 0.042f, colorArgb = 0xFFFFFFFF.toInt(),
                    style = TextStyleSettings(alignment = TextAlignment.CENTER, outlineColorArgb = 0xFF000000.toInt(), outlineWidth = 0.004f, animation = TextAnimationPreset.FADE_IN, isCaption = true),
                )
                else -> TimelineEditor.addStyledTextClip(
                    next, track.id, layer.id, label, currentFrame, dur,
                    x = 0.5f, y = 0.46f, textSize = 0.072f, colorArgb = 0xFFFFE6B8.toInt(),
                    style = TextStyleSettings(fontFamily = "SERIF", bold = true, italic = true, alignment = TextAlignment.CENTER, shadowEnabled = true, animation = TextAnimationPreset.SLIDE_UP),
                )
            }
            return next to "Added ${allItems.first { it.id == itemId }.title} at frame $currentFrame."
        }

        // Overlays & Backgrounds (adds real GraphicElement overlays linked to a Vector/Overlay clip)
        if (itemId.startsWith("ov_")) {
            var next = scene
            val layer = next.layers.firstOrNull { it.kind == LayerKind.VECTOR }
                ?: StudioLayer(name = "Overlays", kind = LayerKind.VECTOR).also { next = TimelineEditor.addLayer(next, it) }
            val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.VECTOR }
                ?: TimelineTrack(name = "Overlays", kind = TimelineTrackKind.VECTOR).also { next = TimelineEditor.addTrack(next, it) }
            val clipId = UUID.randomUUID().toString()
            val dur = safeFps * 5
            next = TimelineEditor.insertClip(
                next,
                track.id,
                TimelineClip(id = clipId, layerId = layer.id, startFrame = currentFrame, durationFrames = dur),
            )
            val elements = when (itemId) {
                "ov_letterbox" -> listOf(
                    GraphicElement(kind = GraphicElementKind.RECTANGLE, x = 0f, y = 0f, width = 1f, height = 0.11f, colorArgb = 0xFF000000.toInt(), timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = dur),
                    GraphicElement(kind = GraphicElementKind.RECTANGLE, x = 0f, y = 0.89f, width = 1f, height = 0.11f, colorArgb = 0xFF000000.toInt(), timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = dur),
                )
                "ov_callout_box" -> listOf(
                    GraphicElement(kind = GraphicElementKind.ROUNDED_RECTANGLE, x = 0.15f, y = 0.18f, width = 0.70f, height = 0.64f, colorArgb = 0xFF4F91D8.toInt(), filled = false, strokeWidth = 0.008f, cornerRadius = 0.03f, timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = dur),
                )
                "ov_accent_badge" -> listOf(
                    GraphicElement(kind = GraphicElementKind.ROUNDED_RECTANGLE, x = 0.05f, y = 0.06f, width = 0.34f, height = 0.12f, colorArgb = 0xCC25253A.toInt(), filled = true, cornerRadius = 0.025f, timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = dur),
                )
                "ov_bg_midnight" -> listOf(
                    GraphicElement(kind = GraphicElementKind.RECTANGLE, x = 0f, y = 0f, width = 1f, height = 1f, colorArgb = 0xFF14182B.toInt(), filled = true, timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = dur),
                )
                "ov_bg_space" -> listOf(
                    GraphicElement(kind = GraphicElementKind.RECTANGLE, x = 0f, y = 0f, width = 1f, height = 1f, colorArgb = 0xFF0B1020.toInt(), filled = true, timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = dur),
                )
                else -> listOf(
                    GraphicElement(kind = GraphicElementKind.RECTANGLE, x = 0f, y = 0f, width = 1f, height = 1f, colorArgb = 0xFF261F1C.toInt(), filled = true, timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = dur),
                )
            }
            next = next.copy(graphics = next.graphics + elements)
            return next to "Added ${allItems.first { it.id == itemId }.title} at frame $currentFrame."
        }

        // Built-in Lottie Vector Stickers
        if (itemId.startsWith("lot_")) {
            var next = scene
            val layer = next.layers.firstOrNull { it.kind == LayerKind.VECTOR }
                ?: StudioLayer(name = "Lottie Stickers", kind = LayerKind.VECTOR).also { next = TimelineEditor.addLayer(next, it) }
            val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.VECTOR }
                ?: TimelineTrack(name = "Lottie Stickers", kind = TimelineTrackKind.VECTOR).also { next = TimelineEditor.addTrack(next, it) }
            val clipId = UUID.randomUUID().toString()
            val dur = safeFps * 4
            next = TimelineEditor.insertClip(
                next,
                track.id,
                TimelineClip(id = clipId, layerId = layer.id, startFrame = currentFrame, durationFrames = dur),
            )
            val colorNorm = when (itemId) {
                "lot_pulse" -> "[0.51,0.85,0.77,1]"
                "lot_orbit" -> "[0.48,0.38,1,1]"
                else -> "[1,0.78,0.43,1]"
            }
            val lottieJson = """{"v":"5.7.4","fr":24,"ip":0,"op":48,"w":120,"h":120,"nm":"Sticker","ddd":0,"assets":[],"layers":[{"ddd":0,"ind":1,"ty":4,"nm":"Shape","sr":1,"ks":{"o":{"a":0,"k":100},"r":{"a":1,"k":[{"t":0,"s":[0]},{"t":48,"s":[360]}]},"p":{"a":0,"k":[60,60,0]},"a":{"a":0,"k":[0,0,0]},"s":{"a":1,"k":[{"t":0,"s":[75,75,100]},{"t":24,"s":[105,105,100]},{"t":48,"s":[75,75,100]}]}},"shapes":[{"ty":"el","p":{"a":0,"k":[0,0]},"s":{"a":0,"k":[70,70]}},{"ty":"st","c":{"a":0,"k":$colorNorm},"w":{"a":0,"k":8}}],"ip":0,"op":48,"st":0}]}"""
            val elem = GraphicElement(
                kind = GraphicElementKind.LOTTIE,
                x = 0.72f,
                y = 0.14f,
                width = 0.18f,
                height = 0.18f,
                timelineClipId = clipId,
                timelineStartFrame = currentFrame,
                timelineDurationFrames = dur,
                lottieJson = lottieJson,
            )
            return next.copy(graphics = next.graphics + elem) to "Added ${allItems.first { it.id == itemId }.title} at frame $currentFrame."
        }

        return scene to "Unknown creative asset item."
    }
}
