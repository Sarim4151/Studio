package com.sarim.studio.library

import com.donnclab.kinetiframe.core.actor.motion.PerformancePlayback
import com.sarim.studio.editor.CharacterAnimationEngine
import com.sarim.studio.editor.CreativeAssetCategory
import com.sarim.studio.editor.CreativeAssetLibrary
import com.sarim.studio.editor.KinetiFrameRigBridge
import com.sarim.studio.editor.TimelineEditor
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.AudioClipMixSettings
import com.sarim.studio.model.ClipColorGrade
import com.sarim.studio.model.ClipTransition
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.ClipVisualEffect
import com.sarim.studio.model.ClipVisualEffectType
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.ParticleEmitter
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TextAlignment
import com.sarim.studio.model.TextAnimationPreset
import com.sarim.studio.model.TextStyleSettings
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import java.io.File

/**
 * Unified Phase 5 Creative Asset Registry.
 * Combines all 43 existing CreativeAssetLibrary items, extended transitions/VFX/LUTs/particles/
 * characters/motion-clips/infographics/templates, starter CC0 audio, installed packs, and
 * imported AssetStore records without duplicating existing TimelineEditor logic.
 */
object UnifiedAssetRegistry {

    private val extendedBuiltInAssets: List<LibraryAssetMetadata> = listOf(
        // Extended Transitions (6)
        LibraryAssetMetadata("tr_slide_right", "Slide Right", LibraryCategory.TRANSITIONS, "Slides", "0.5s push from left to right", listOf("transition", "slide", "push"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFF7B61FF, previewKind = AssetPreviewKind.TRANSITION_SWEEP),
        LibraryAssetMetadata("tr_slide_up", "Slide Up", LibraryCategory.TRANSITIONS, "Slides", "0.5s vertical upward push", listOf("transition", "slide", "vertical"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFF4EAA91, previewKind = AssetPreviewKind.TRANSITION_SWEEP),
        LibraryAssetMetadata("tr_slide_down", "Slide Down", LibraryCategory.TRANSITIONS, "Slides", "0.5s vertical downward push", listOf("transition", "slide", "vertical"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFF3F8E7B, previewKind = AssetPreviewKind.TRANSITION_SWEEP),
        LibraryAssetMetadata("tr_rotate", "Spin Reveal", LibraryCategory.TRANSITIONS, "Dynamic", "Dynamic scale + rotation transition", listOf("transition", "rotate", "spin"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFFE05A52, previewKind = AssetPreviewKind.TRANSITION_SWEEP),
        LibraryAssetMetadata("tr_circle_reveal", "Circle Iris Reveal", LibraryCategory.TRANSITIONS, "Shape", "Expanding circular iris reveal", listOf("transition", "circle", "mask", "iris"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFFD98A3E, previewKind = AssetPreviewKind.TRANSITION_SWEEP),
        LibraryAssetMetadata("tr_glitch_cut", "Glitch Cut", LibraryCategory.TRANSITIONS, "Glitch", "Digital horizontal jitter cut", listOf("transition", "glitch", "cyber"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFF38BDF8, previewKind = AssetPreviewKind.TRANSITION_SWEEP),
        LibraryAssetMetadata("tr_flash_white", "Flash Dissolve", LibraryCategory.TRANSITIONS, "Light", "Bright white flash impact transition", listOf("transition", "flash", "light"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFFFFE6B8, previewKind = AssetPreviewKind.TRANSITION_SWEEP),

        // Video Effects (6)
        LibraryAssetMetadata("vfx_none", "Clear Video Effect", LibraryCategory.VIDEO_EFFECTS, "Reset", "Remove clip visual effect", listOf("effect", "reset"), accentHex = 0xFF6B6B80, previewKind = AssetPreviewKind.COLOR_SWATCH),
        LibraryAssetMetadata("vfx_glitch", "Cyber Glitch", LibraryCategory.VIDEO_EFFECTS, "Distortion", "Animated horizontal digital scan bands", listOf("effect", "glitch", "distortion"), supportedParams = listOf(AssetParamKey.INTENSITY, AssetParamKey.SPEED), accentHex = 0xFF38BDF8, previewKind = AssetPreviewKind.COLOR_SWATCH),
        LibraryAssetMetadata("vfx_light_leak", "Warm Light Leak", LibraryCategory.VIDEO_EFFECTS, "Light", "Drifting warm film light flare", listOf("effect", "light", "flare", "cinematic"), supportedParams = listOf(AssetParamKey.INTENSITY, AssetParamKey.SPEED), accentHex = 0xFFE6A145, previewKind = AssetPreviewKind.COLOR_SWATCH),
        LibraryAssetMetadata("vfx_film_grain", "35mm Film Grain", LibraryCategory.VIDEO_EFFECTS, "Film", "Deterministic organic grain texture", listOf("effect", "film", "grain", "retro"), supportedParams = listOf(AssetParamKey.INTENSITY), accentHex = 0xFFC4B5A0, previewKind = AssetPreviewKind.COLOR_SWATCH),
        LibraryAssetMetadata("vfx_vignette", "Dark Vignette", LibraryCategory.VIDEO_EFFECTS, "Cinematic", "Atmospheric edge darkening for myth/drama", listOf("effect", "vignette", "dark", "mythology"), supportedParams = listOf(AssetParamKey.INTENSITY), accentHex = 0xFF232638, previewKind = AssetPreviewKind.COLOR_SWATCH),
        LibraryAssetMetadata("vfx_chromatic", "Chromatic Edge Split", LibraryCategory.VIDEO_EFFECTS, "Distortion", "Subtle RGB edge fringe accent", listOf("effect", "chromatic", "rgb", "glitch"), supportedParams = listOf(AssetParamKey.INTENSITY), accentHex = 0xFFE05A52, previewKind = AssetPreviewKind.COLOR_SWATCH),

        // LUTs & Color Presets (5)
        LibraryAssetMetadata("lut_teal_orange", "Teal & Orange LUT", LibraryCategory.LUTS_COLOR_PRESETS, "Cinema LUTs", "Blockbuster contrast & warm skin tones", listOf("lut", "color", "teal", "orange"), accentHex = 0xFF2B9EB3, previewKind = AssetPreviewKind.COLOR_SWATCH),
        LibraryAssetMetadata("lut_matte_film", "Matte Documentary LUT", LibraryCategory.LUTS_COLOR_PRESETS, "Film LUTs", "Lifted blacks & soft editorial tone", listOf("lut", "matte", "film", "documentary"), accentHex = 0xFF9E8C7A, previewKind = AssetPreviewKind.COLOR_SWATCH),
        LibraryAssetMetadata("lut_cyber_neon", "Cyber Neon LUT", LibraryCategory.LUTS_COLOR_PRESETS, "Stylized LUTs", "High-contrast cool neon saturation", listOf("lut", "cyber", "neon"), accentHex = 0xFF7B61FF, previewKind = AssetPreviewKind.COLOR_SWATCH),
        LibraryAssetMetadata("lut_mythic_gold", "Mythic Ember Gold LUT", LibraryCategory.LUTS_COLOR_PRESETS, "Mood LUTs", "Deep shadows & warm bronze/gold highlights", listOf("lut", "mythology", "gold", "history"), accentHex = 0xFFE5A93C, previewKind = AssetPreviewKind.COLOR_SWATCH),
        LibraryAssetMetadata("lut_arctic_blue", "Arctic Blue LUT", LibraryCategory.LUTS_COLOR_PRESETS, "Mood LUTs", "Crisp cold science & space grade", listOf("lut", "blue", "science", "space"), accentHex = 0xFF4F91D8, previewKind = AssetPreviewKind.COLOR_SWATCH),

        // Particles & VFX (4)
        LibraryAssetMetadata("pt_sparks", "Golden Sparks", LibraryCategory.PARTICLES_VFX, "Sparks", "Upward drifting warm impact sparks", listOf("particles", "sparks", "embers"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS, AssetParamKey.INTENSITY, AssetParamKey.COLOR_HEX), accentHex = 0xFFFFC66D, previewKind = AssetPreviewKind.PARTICLE_BURST),
        LibraryAssetMetadata("pt_snow", "Soft Snowfall", LibraryCategory.PARTICLES_VFX, "Weather", "Gentle downward drifting snow particles", listOf("particles", "snow", "weather"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS, AssetParamKey.INTENSITY), accentHex = 0xFFE2F1FF, previewKind = AssetPreviewKind.PARTICLE_BURST),
        LibraryAssetMetadata("pt_embers", "Mythic Embers", LibraryCategory.PARTICLES_VFX, "Atmosphere", "Slow rising ember glow for dark scenes", listOf("particles", "embers", "mythology", "fire"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS, AssetParamKey.INTENSITY), accentHex = 0xFFE05A52, previewKind = AssetPreviewKind.PARTICLE_BURST),
        LibraryAssetMetadata("pt_dust_motes", "Floating Dust Motes", LibraryCategory.PARTICLES_VFX, "Atmosphere", "Subtle ambient light motes", listOf("particles", "dust", "ambient"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS, AssetParamKey.INTENSITY), accentHex = 0xFF83D9C4, previewKind = AssetPreviewKind.PARTICLE_BURST),

        // Motion Graphics, Shapes & Diagrams (4)
        LibraryAssetMetadata("mg_arrow_flow", "Animated Flow Bar", LibraryCategory.SHAPES_DIAGRAMS, "Infographics", "Editable horizontal progress/flow bar", listOf("diagram", "bar", "infographic", "arrow"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS, AssetParamKey.COLOR_HEX), accentHex = 0xFF38BDF8, previewKind = AssetPreviewKind.SHAPE_VECTOR),
        LibraryAssetMetadata("mg_callout_pointer", "Editable Callout Card", LibraryCategory.MOTION_GRAPHICS, "Callouts", "Animated callout box with custom label", listOf("callout", "label", "motion graphics"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS, AssetParamKey.CUSTOM_TEXT, AssetParamKey.COLOR_HEX), accentHex = 0xFF7B61FF, previewKind = AssetPreviewKind.SHAPE_VECTOR),
        LibraryAssetMetadata("mg_timeline_node", "Timeline Milestone", LibraryCategory.SHAPES_DIAGRAMS, "Timelines", "Editable historical/science timeline badge", listOf("timeline", "history", "diagram"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS, AssetParamKey.CUSTOM_TEXT), accentHex = 0xFFE5A93C, previewKind = AssetPreviewKind.SHAPE_VECTOR),
        LibraryAssetMetadata("mg_stat_badge", "Animated Stat Pill", LibraryCategory.TEXT_STYLES, "Data Callouts", "Bold metric callout badge", listOf("stat", "number", "typography", "chart"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS, AssetParamKey.CUSTOM_TEXT), accentHex = 0xFF4EAA91, previewKind = AssetPreviewKind.TYPOGRAPHY),

        // Character Rigs (4)
        LibraryAssetMetadata("rig_tavi", "Tavi (4-View Actor)", LibraryCategory.CHARACTER_RIGS, "2D Actors", "KinetiFrame 4-view presenter rig with IK & expressions", listOf("character", "rig", "tavi", "presenter"), accentHex = 0xFF7B61FF, previewKind = AssetPreviewKind.CHARACTER_RIG),
        LibraryAssetMetadata("rig_robot", "2D Explainer Robot", LibraryCategory.CHARACTER_RIGS, "Tech Actors", "Articulated chassis & visor rig", listOf("character", "rig", "robot", "tech"), accentHex = 0xFF83D9C4, previewKind = AssetPreviewKind.CHARACTER_RIG),
        LibraryAssetMetadata("rig_winged", "Winged Creature Rig", LibraryCategory.CHARACTER_RIGS, "Creatures", "Two-wing + tail aerodynamic rig", listOf("character", "rig", "bird", "wing"), accentHex = 0xFF4F91D8, previewKind = AssetPreviewKind.CHARACTER_RIG),
        LibraryAssetMetadata("rig_quadruped", "Quadruped Creature Rig", LibraryCategory.CHARACTER_RIGS, "Creatures", "Four-legged creature rig with tail", listOf("character", "rig", "animal", "quadruped"), accentHex = 0xFFD98A3E, previewKind = AssetPreviewKind.CHARACTER_RIG),

        // Character Motion Clips (5)
        LibraryAssetMetadata("cm_present_bounce", "Host Present Bounce", LibraryCategory.CHARACTER_MOTION_CLIPS, "Presenter", "Upbeat presenter bounce + AI IK gestures", listOf("motion", "character", "bounce", "host"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFF7B61FF, previewKind = AssetPreviewKind.MOTION_CURVE),
        LibraryAssetMetadata("cm_walk_across", "Walk Across Frame", LibraryCategory.CHARACTER_MOTION_CLIPS, "Locomotion", "Root walk-across + IK arm swing", listOf("motion", "character", "walk"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFF4EAA91, previewKind = AssetPreviewKind.MOTION_CURVE),
        LibraryAssetMetadata("cm_wave_greet", "Wave & Greet", LibraryCategory.CHARACTER_MOTION_CLIPS, "Gestures", "Opening greeting wave + IK reach", listOf("motion", "character", "wave", "greet"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFFE6A145, previewKind = AssetPreviewKind.MOTION_CURVE),
        LibraryAssetMetadata("cm_jump_arc", "Energetic Jump Arc", LibraryCategory.CHARACTER_MOTION_CLIPS, "Action", "Parabolic jump arc + follow-through", listOf("motion", "character", "jump"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFFE05A52, previewKind = AssetPreviewKind.MOTION_CURVE),
        LibraryAssetMetadata("cm_hover_float", "Zero-G Hover Float", LibraryCategory.CHARACTER_MOTION_CLIPS, "Space & Myth", "Smooth floating bob for cosmic/myth scenes", listOf("motion", "character", "hover", "space"), supportedParams = listOf(AssetParamKey.DURATION_SECONDS), accentHex = 0xFF38BDF8, previewKind = AssetPreviewKind.MOTION_CURVE),

        // Scene Composition Templates (3)
        LibraryAssetMetadata("tpl_what_if_why", "WHAT / IF / WHY Explainer", LibraryCategory.SCENE_TEMPLATES, "YouTube Templates", "Title + Tavi presenter + dark backdrop + sparks", listOf("template", "what if why", "explainer", "youtube"), supportedParams = listOf(AssetParamKey.CUSTOM_TEXT), accentHex = 0xFF7B61FF, previewKind = AssetPreviewKind.TEMPLATE_LAYOUT),
        LibraryAssetMetadata("tpl_myth_reveal", "Dark Myth Reveal", LibraryCategory.SCENE_TEMPLATES, "Mythology", "Charcoal backdrop + embers + serif chapter card", listOf("template", "mythology", "history", "dark"), supportedParams = listOf(AssetParamKey.CUSTOM_TEXT), accentHex = 0xFFE5A93C, previewKind = AssetPreviewKind.TEMPLATE_LAYOUT),
        LibraryAssetMetadata("tpl_data_explainer", "Data & Chart Callout", LibraryCategory.SCENE_TEMPLATES, "Infographics", "Midnight backdrop + flow bar + lower third", listOf("template", "chart", "data", "infographic"), supportedParams = listOf(AssetParamKey.CUSTOM_TEXT), accentHex = 0xFF38BDF8, previewKind = AssetPreviewKind.TEMPLATE_LAYOUT),
    )

    fun mapCorePreset(item: com.sarim.studio.editor.CreativePresetItem): LibraryAssetMetadata {
        val cat = when (item.category) {
            CreativeAssetCategory.TRANSITIONS -> LibraryCategory.TRANSITIONS
            CreativeAssetCategory.COLOR_GRADING -> LibraryCategory.LUTS_COLOR_PRESETS
            CreativeAssetCategory.MOTION_FX -> LibraryCategory.ANIMATION_PRESETS
            CreativeAssetCategory.TITLES ->
                if (item.id == "txt_lower_third") LibraryCategory.LOWER_THIRDS else LibraryCategory.ANIMATED_TITLES
            CreativeAssetCategory.OVERLAYS -> when {
                item.id.startsWith("lot_") -> LibraryCategory.STICKERS_ICONS
                item.id.startsWith("ov_bg_") -> LibraryCategory.BACKGROUNDS_TEXTURES
                else -> LibraryCategory.MASKS_OVERLAYS
            }
            CreativeAssetCategory.MASKS_PIP -> LibraryCategory.MASKS_OVERLAYS
        }
        val params = when (item.category) {
            CreativeAssetCategory.TRANSITIONS -> listOf(AssetParamKey.DURATION_SECONDS)
            CreativeAssetCategory.TITLES -> listOf(AssetParamKey.CUSTOM_TEXT, AssetParamKey.DURATION_SECONDS)
            else -> emptyList()
        }
        val preview = when (item.category) {
            CreativeAssetCategory.TRANSITIONS -> AssetPreviewKind.TRANSITION_SWEEP
            CreativeAssetCategory.COLOR_GRADING -> AssetPreviewKind.COLOR_SWATCH
            CreativeAssetCategory.MOTION_FX -> AssetPreviewKind.MOTION_CURVE
            CreativeAssetCategory.TITLES -> AssetPreviewKind.TYPOGRAPHY
            else -> AssetPreviewKind.SHAPE_VECTOR
        }
        return LibraryAssetMetadata(
            id = item.id,
            name = item.title,
            category = cat,
            subcategory = item.category.label,
            description = item.subtitle,
            tags = listOf(item.category.label.lowercase(), item.title.lowercase()),
            supportedParams = params,
            accentHex = item.accentHex,
            previewKind = preview,
        )
    }

    fun mapImportedRecord(record: AssetRecord): LibraryAssetMetadata {
        val cat = when (record.type) {
            AssetType.AUDIO -> LibraryCategory.SOUND_EFFECTS
            AssetType.FONT -> LibraryCategory.TEXT_STYLES
            AssetType.TEXTURE, AssetType.HDRI -> LibraryCategory.BACKGROUNDS_TEXTURES
            else -> LibraryCategory.CUSTOM_PACKS
        }
        val preview = when (record.type) {
            AssetType.AUDIO -> AssetPreviewKind.AUDIO_WAVEFORM
            AssetType.IMAGE, AssetType.TEXTURE, AssetType.VIDEO -> AssetPreviewKind.MEDIA_THUMBNAIL
            else -> AssetPreviewKind.SHAPE_VECTOR
        }
        return LibraryAssetMetadata(
            id = "imported_${record.id}",
            name = record.title,
            category = cat,
            subcategory = record.provider.ifBlank { "Imported" },
            description = record.description.ifBlank { "${record.type.name} · ${record.mimeType}" },
            tags = listOf(record.type.name.lowercase(), record.provider.lowercase()),
            creator = record.creator.ifBlank { record.provider },
            sourceUrl = record.sourceUrl,
            licenseId = record.licenseId,
            licenseTerms = record.restrictions.ifBlank { "Imported asset (${record.licenseId})" },
            attributionText = record.attribution,
            fileFormat = record.mimeType.substringAfter('/', "bin"),
            sha256 = record.sha256,
            byteSize = record.byteSize,
            bundled = false,
            installed = true,
            packId = "user-imported",
            previewKind = preview,
            localRelativePath = record.relativePath,
            externalAssetId = record.id,
            durationMs = record.durationMs,
        )
    }

    fun collectCatalog(
        packManager: AssetPackManager? = null,
        importedAssets: List<AssetRecord> = emptyList(),
    ): List<LibraryAssetMetadata> {
        val core = CreativeAssetLibrary.allItems.map(::mapCorePreset)
        val audioStarter = packManager?.ensureStarterAudioAssets().orEmpty()
        val packAssets = packManager?.listInstalledPackAssets().orEmpty()
        val imported = importedAssets.map(::mapImportedRecord)
        return (core + extendedBuiltInAssets + audioStarter + packAssets + imported)
            .distinctBy { it.id }
    }

    fun filterCatalog(
        catalog: List<LibraryAssetMetadata>,
        query: LibraryFilterQuery,
        state: LibraryUserState = LibraryUserState(),
    ): List<LibraryAssetMetadata> {
        val q = query.searchQuery.trim().lowercase()
        return catalog.filter { item ->
            val matchesCategory = query.category == null || item.category == query.category
            val matchesSub = query.subcategory.isNullOrBlank() || item.subcategory.equals(query.subcategory, ignoreCase = true)
            val matchesInstalled = !query.installedOnly || item.installed
            val matchesFav = !query.favoritesOnly || item.id in state.favoriteIds
            val matchesRecent = !query.recentsOnly || item.id in state.recentIds
            val matchesLicense = query.licenseFilter.isNullOrBlank() || item.licenseId.contains(query.licenseFilter, ignoreCase = true)
            val matchesSearch = q.isBlank() ||
                item.name.lowercase().contains(q) ||
                item.description.lowercase().contains(q) ||
                item.category.label.lowercase().contains(q) ||
                item.tags.any { it.lowercase().contains(q) }
            matchesCategory && matchesSub && matchesInstalled && matchesFav && matchesRecent && matchesLicense && matchesSearch
        }
    }

    /**
     * Applies any unified LibraryAssetMetadata item to the active StudioScene with customizable parameters.
     */
    fun applyAsset(
        scene: StudioScene,
        asset: LibraryAssetMetadata,
        selectedTrackId: String?,
        selectedClipId: String?,
        currentFrame: Int,
        fps: Int,
        params: AssetApplyParams = AssetApplyParams(),
    ): Pair<StudioScene, String> {
        val safeFps = fps.coerceAtLeast(1)
        val itemId = asset.id

        // Delegate existing core CreativeAssetLibrary IDs directly
        if (CreativeAssetLibrary.allItems.any { it.id == itemId }) {
            // If user customized transition duration, honor params.durationSeconds
            if (itemId.startsWith("tr_") && selectedTrackId != null && selectedClipId != null) {
                val (baseScene, baseMsg) = CreativeAssetLibrary.applyItem(
                    scene, itemId, selectedTrackId, selectedClipId, currentFrame, safeFps, params.customText,
                )
                if (itemId != "tr_none") {
                    val durFrames = (params.durationSeconds * safeFps).toInt().coerceIn(2, 240)
                    val track = baseScene.tracks.firstOrNull { it.id == selectedTrackId }
                    val clip = track?.clips?.firstOrNull { it.id == selectedClipId }
                    if (clip != null) {
                        return TimelineEditor.setClipTransitionIn(
                            baseScene, selectedTrackId, selectedClipId,
                            clip.transitionIn.copy(durationFrames = durFrames),
                        ) to "$baseMsg (${durFrames}f)"
                    }
                }
                return baseScene to baseMsg
            }
            return CreativeAssetLibrary.applyItem(
                scene, itemId, selectedTrackId, selectedClipId, currentFrame, safeFps, params.customText,
            )
        }

        // Extended Transitions
        val extTransition = mapOf(
            "tr_slide_right" to ClipTransitionType.SLIDE_RIGHT,
            "tr_slide_up" to ClipTransitionType.SLIDE_UP,
            "tr_slide_down" to ClipTransitionType.SLIDE_DOWN,
            "tr_rotate" to ClipTransitionType.ROTATE_IN,
            "tr_circle_reveal" to ClipTransitionType.CIRCLE_REVEAL,
            "tr_glitch_cut" to ClipTransitionType.GLITCH_CUT,
            "tr_flash_white" to ClipTransitionType.FLASH_WHITE,
        )[itemId]
        if (extTransition != null) {
            val tId = selectedTrackId ?: return scene to "Select a timeline clip first to apply ${asset.name}."
            val cId = selectedClipId ?: return scene to "Select a timeline clip first to apply ${asset.name}."
            val durFrames = (params.durationSeconds * safeFps).toInt().coerceIn(2, 240)
            return TimelineEditor.setClipTransitionIn(
                scene, tId, cId, ClipTransition(extTransition, durFrames),
            ) to "Applied ${asset.name} (${durFrames}f)."
        }

        // Video Effects
        val vfxType = mapOf(
            "vfx_none" to ClipVisualEffectType.NONE,
            "vfx_glitch" to ClipVisualEffectType.GLITCH,
            "vfx_light_leak" to ClipVisualEffectType.LIGHT_LEAK,
            "vfx_film_grain" to ClipVisualEffectType.FILM_GRAIN,
            "vfx_vignette" to ClipVisualEffectType.VIGNETTE,
            "vfx_chromatic" to ClipVisualEffectType.CHROMATIC_SPLIT,
        )[itemId]
        if (vfxType != null) {
            val tId = selectedTrackId ?: return scene to "Select a clip first to apply ${asset.name}."
            val cId = selectedClipId ?: return scene to "Select a clip first to apply ${asset.name}."
            val updated = scene.copy(
                tracks = scene.tracks.map { tr ->
                    if (tr.id != tId) tr else tr.copy(
                        clips = tr.clips.map { cl ->
                            if (cl.id != cId) cl else cl.copy(
                                visualEffect = ClipVisualEffect(vfxType, params.intensity.coerceIn(0f, 1f), params.speed.coerceIn(0.1f, 4f)),
                            )
                        },
                    )
                },
            )
            return updated to "Applied ${asset.name} effect."
        }

        // LUTs & Color Presets
        val lutPreset = mapOf(
            "lut_teal_orange" to "TEAL_ORANGE",
            "lut_matte_film" to "MATTE_FILM",
            "lut_cyber_neon" to "CYBER_NEON",
            "lut_mythic_gold" to "MYTHIC_GOLD",
            "lut_arctic_blue" to "ARCTIC_BLUE",
        )[itemId]
        if (lutPreset != null) {
            val tId = selectedTrackId ?: return scene to "Select a clip first to apply ${asset.name}."
            val cId = selectedClipId ?: return scene to "Select a clip first to apply ${asset.name}."
            return TimelineEditor.setClipColorGrade(scene, tId, cId, ClipColorGrade(preset = lutPreset)) to "Applied ${asset.name}."
        }

        // Particle Systems
        if (itemId.startsWith("pt_")) {
            val startSec = currentFrame.toFloat() / safeFps
            val durSec = params.durationSeconds.coerceIn(1f, 30f)
            val emitter = when (itemId) {
                "pt_sparks" -> ParticleEmitter(name = "Golden Sparks", x = 0.5f, y = 0.72f, startSeconds = startSec, durationSeconds = durSec, emissionRate = 24f * params.intensity.coerceAtLeast(0.2f), speed = 0.25f, angleDegrees = -90f, spreadDegrees = 70f, gravity = 0.08f, colorArgb = 0xFFFFC66D.toInt())
                "pt_snow" -> ParticleEmitter(name = "Soft Snowfall", x = 0.5f, y = 0.05f, startSeconds = startSec, durationSeconds = durSec, emissionRate = 18f * params.intensity.coerceAtLeast(0.2f), speed = 0.10f, angleDegrees = 90f, spreadDegrees = 45f, gravity = 0.02f, colorArgb = 0xFFE2F1FF.toInt())
                "pt_embers" -> ParticleEmitter(name = "Mythic Embers", x = 0.5f, y = 0.92f, startSeconds = startSec, durationSeconds = durSec, emissionRate = 16f * params.intensity.coerceAtLeast(0.2f), speed = 0.14f, angleDegrees = -90f, spreadDegrees = 55f, gravity = -0.02f, colorArgb = 0xFFE05A52.toInt())
                else -> ParticleEmitter(name = "Dust Motes", x = 0.5f, y = 0.5f, startSeconds = startSec, durationSeconds = durSec, emissionRate = 10f, speed = 0.04f, angleDegrees = -45f, spreadDegrees = 360f, gravity = 0f, particleSize = 0.005f, colorArgb = 0xFF83D9C4.toInt())
            }
            return scene.copy(particleEmitters = scene.particleEmitters + emitter) to "Added ${asset.name} particle layer."
        }

        // Motion Graphics / Diagrams / Stat Badges
        if (itemId.startsWith("mg_")) {
            var next = scene
            val layer = next.layers.firstOrNull { it.kind == LayerKind.VECTOR }
                ?: StudioLayer(name = "Motion Graphics", kind = LayerKind.VECTOR).also { next = TimelineEditor.addLayer(next, it) }
            val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.VECTOR }
                ?: TimelineTrack(name = "Motion Graphics", kind = TimelineTrackKind.VECTOR).also { next = TimelineEditor.addTrack(next, it) }
            val durFrames = (params.durationSeconds.coerceIn(1f, 15f) * safeFps).toInt().coerceAtLeast(12)
            val clipId = java.util.UUID.randomUUID().toString()
            val label = params.customText.trim().ifBlank { asset.name }
            val graphics = when (itemId) {
                "mg_arrow_flow" -> listOf(
                    GraphicElement(kind = GraphicElementKind.ROUNDED_RECTANGLE, x = 0.15f, y = 0.45f, width = 0.70f, height = 0.06f, startX = 0.15f, startY = 0.45f, endX = 0.15f, endY = 0.45f, colorArgb = params.colorHex.toInt(), timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = durFrames),
                )
                "mg_callout_pointer", "mg_timeline_node" -> listOf(
                    GraphicElement(kind = GraphicElementKind.ROUNDED_RECTANGLE, x = 0.18f, y = 0.25f, width = 0.42f, height = 0.12f, colorArgb = 0xCC121628.toInt(), timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = durFrames),
                    GraphicElement(kind = GraphicElementKind.TEXT, x = 0.21f, y = 0.29f, text = label, textSize = 0.045f, colorArgb = 0xFFFFFFFF.toInt(), textStyle = TextStyleSettings(bold = true, animation = TextAnimationPreset.POP_IN), timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = durFrames),
                )
                else -> listOf(
                    GraphicElement(kind = GraphicElementKind.TEXT, x = 0.5f, y = 0.22f, text = label, textSize = 0.06f, colorArgb = 0xFF83D9C4.toInt(), textStyle = TextStyleSettings(bold = true, alignment = TextAlignment.CENTER, backgroundColorArgb = 0xCC101828.toInt(), animation = TextAnimationPreset.POP_IN), timelineClipId = clipId, timelineStartFrame = currentFrame, timelineDurationFrames = durFrames),
                )
            }
            next = next.copy(
                graphics = next.graphics + graphics,
                tracks = next.tracks.map { t ->
                    if (t.id == track.id) t.copy(clips = t.clips + TimelineClip(id = clipId, layerId = layer.id, startFrame = currentFrame, durationFrames = durFrames)) else t
                },
            )
            return next to "Added ${asset.name} to timeline."
        }

        // Character Rigs
        if (itemId.startsWith("rig_")) {
            val rig = when (itemId) {
                "rig_tavi" -> CharacterAnimationEngine.createTaviRig()
                "rig_robot" -> CharacterAnimationEngine.createRobotRig()
                "rig_winged" -> CharacterAnimationEngine.createWingedCreatureRig()
                else -> CharacterAnimationEngine.createQuadrupedRig()
            }
            return scene.copy(characterRigs = scene.characterRigs + rig) to "Added ${rig.name} character rig."
        }

        // Character Motion Clips (applies to existing rig or spawns Tavi if none present)
        if (itemId.startsWith("cm_")) {
            val preset = when (itemId) {
                "cm_present_bounce" -> KinetiFrameRigBridge.RootMotionPresetKind.PRESENT_BOUNCE
                "cm_walk_across" -> KinetiFrameRigBridge.RootMotionPresetKind.WALK_ACROSS
                "cm_wave_greet" -> KinetiFrameRigBridge.RootMotionPresetKind.WAVE_GREET
                "cm_jump_arc" -> KinetiFrameRigBridge.RootMotionPresetKind.JUMP_ARC
                else -> KinetiFrameRigBridge.RootMotionPresetKind.HOVER_FLOAT
            }
            val rigs = if (scene.characterRigs.isEmpty()) listOf(CharacterAnimationEngine.createTaviRig()) else scene.characterRigs
            val updatedRigs = rigs.map { rig ->
                val withMotion = KinetiFrameRigBridge.applyPresetRootMotionProgram(
                    rig, preset, totalFrames = scene.durationFrames.coerceAtLeast(24), fps = safeFps, playback = PerformancePlayback.LOOP,
                )
                KinetiFrameRigBridge.applyAutomaticAiGesturePose(withMotion, scene.durationFrames.coerceAtLeast(24), safeFps)
            }
            return scene.copy(characterRigs = updatedRigs) to "Applied ${asset.name} to character rig."
        }

        // Starter Audio SFX / Music
        if (asset.category == LibraryCategory.SOUND_EFFECTS || asset.category == LibraryCategory.LICENSED_MUSIC) {
            if (asset.localRelativePath.isBlank()) return scene to "Audio file not generated yet."
            var next = scene
            val layer = next.layers.firstOrNull { it.kind == LayerKind.AUDIO }
                ?: StudioLayer(name = "SFX & Music", kind = LayerKind.AUDIO).also { next = TimelineEditor.addLayer(next, it) }
            val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.AUDIO }
                ?: TimelineTrack(name = "SFX & Music", kind = TimelineTrackKind.AUDIO).also { next = TimelineEditor.addTrack(next, it) }
            val durFrames = ((asset.durationMs.coerceAtLeast(250L) / 1000f) * safeFps).toInt().coerceAtLeast(4)
            val uri = if (asset.localRelativePath.startsWith("/")) File(asset.localRelativePath).toURI().toString() else asset.localRelativePath
            val clip = TimelineClip(
                layerId = layer.id,
                startFrame = currentFrame,
                durationFrames = durFrames,
                sourceUri = uri,
                sourceMimeType = "audio/wav",
                sourceDurationMs = asset.durationMs,
                assetId = asset.externalAssetId ?: asset.id,
                audioMix = AudioClipMixSettings(
                    volume = if (asset.category == LibraryCategory.LICENSED_MUSIC) 0.45f else 0.9f,
                    duckingGroup = if (asset.category == LibraryCategory.LICENSED_MUSIC) "bgm" else null,
                ),
            )
            next = next.copy(
                tracks = next.tracks.map { t -> if (t.id == track.id) t.copy(clips = t.clips + clip) else t },
            )
            return next to "Inserted ${asset.name} on audio track at frame $currentFrame."
        }

        // Scene Templates
        if (itemId.startsWith("tpl_")) {
            var next = scene
            val bgId = if (itemId == "tpl_myth_reveal") "ov_bg_warm" else if (itemId == "tpl_data_explainer") "ov_bg_midnight" else "ov_bg_space"
            next = CreativeAssetLibrary.applyItem(next, bgId, null, null, currentFrame, safeFps).first
            val titleText = params.customText.trim().ifBlank { asset.name }
            next = CreativeAssetLibrary.applyItem(next, "txt_minimal_title", null, null, currentFrame, safeFps, titleText).first
            if (itemId == "tpl_what_if_why") {
                val tavi = KinetiFrameRigBridge.applyAutomaticAiGesturePose(CharacterAnimationEngine.createTaviRig(), next.durationFrames.coerceAtLeast(24), safeFps)
                next = next.copy(characterRigs = next.characterRigs + tavi)
            } else if (itemId == "tpl_myth_reveal") {
                next = applyAsset(next, extendedBuiltInAssets.first { it.id == "pt_embers" }, null, null, currentFrame, safeFps, params).first
            } else if (itemId == "tpl_data_explainer") {
                next = applyAsset(next, extendedBuiltInAssets.first { it.id == "mg_arrow_flow" }, null, null, currentFrame, safeFps, params).first
            }
            return next to "Applied ${asset.name} composition template."
        }

        return scene to "Ready: ${asset.name} (${asset.category.label})."
    }

    /**
     * Replaces an existing clip's asset reference (e.g. swapping transition, LUT, or SFX)
     * while preserving clip timing and undoability.
     */
    fun replaceClipAsset(
        scene: StudioScene,
        trackId: String,
        clipId: String,
        replacement: LibraryAssetMetadata,
        fps: Int,
        params: AssetApplyParams = AssetApplyParams(),
    ): Pair<StudioScene, String> {
        val track = scene.tracks.firstOrNull { it.id == trackId } ?: return scene to "Track not found."
        val clip = track.clips.firstOrNull { it.id == clipId } ?: return scene to "Clip not found."
        if (replacement.category == LibraryCategory.SOUND_EFFECTS || replacement.category == LibraryCategory.LICENSED_MUSIC) {
            val uri = if (replacement.localRelativePath.startsWith("/")) File(replacement.localRelativePath).toURI().toString() else replacement.localRelativePath
            val updated = scene.copy(
                tracks = scene.tracks.map { tr ->
                    if (tr.id != trackId) tr else tr.copy(
                        clips = tr.clips.map { cl ->
                            if (cl.id != clipId) cl else cl.copy(
                                sourceUri = uri,
                                sourceDurationMs = replacement.durationMs,
                                assetId = replacement.externalAssetId ?: replacement.id,
                            )
                        },
                    )
                },
            )
            return updated to "Replaced clip audio with ${replacement.name}."
        }
        return applyAsset(scene, replacement, trackId, clipId, clip.startFrame, fps, params)
    }
}

/**
 * Read-only discovery index for the AI Director (Phase 5 hook; Phase 6 auto-editing remains separate).
 */
object AssetRecommendationIndex {
    fun recommendInstalledAssets(
        catalog: List<LibraryAssetMetadata>,
        topicOrMood: String,
        category: LibraryCategory? = null,
        limit: Int = 5,
    ): List<LibraryAssetMetadata> {
        val tokens = topicOrMood.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .toSet()
        return catalog
            .asSequence()
            .filter { it.installed && (category == null || it.category == category) }
            .map { item ->
                val haystack = "${item.name} ${item.description} ${item.tags.joinToString(" ")}".lowercase()
                val score = if (tokens.isEmpty()) 1 else tokens.count { it in haystack }
                item to score
            }
            .filter { it.second > 0 || tokens.isEmpty() }
            .sortedByDescending { it.second }
            .take(limit.coerceIn(1, 20))
            .map { it.first }
            .toList()
    }
}
