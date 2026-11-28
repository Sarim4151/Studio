package com.sarim.studio.plugins

/** Trusted plugins are statically linked modules; remote manifests never execute code. */
data class StudioPluginDescriptor(
    val id: String,
    val name: String,
    val description: String,
    val category: PluginCategory,
    val version: String = "1.0.0",
    val capabilities: Set<PluginCapability>,
    val maturity: PluginMaturity,
    val worksOffline: Boolean,
) {
    init {
        require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid plugin ID" }
        require(name.isNotBlank() && description.isNotBlank() && version.isNotBlank())
        require(capabilities.isNotEmpty()) { "A plugin must declare at least one capability" }
    }
}

enum class PluginCategory { VISUALS, ANIMATION, THREE_D, AUDIO, AI_ASSISTANCE, ASSET_SOURCES, WORKFLOW }

enum class PluginCapability {
    PROCEDURAL_GRAPHICS, VECTOR_ARTWORK, PARTICLE_EFFECTS, TYPOGRAPHY,
    SKELETAL_ANIMATION, INVERSE_KINEMATICS, CAMERA_ANIMATION, THREE_D_SCENES,
    AUDIO_MIXING, AUDIO_PROCESSING, ASSET_DISCOVERY, AI_ASSISTANCE,
    TIMELINE_EDITING, VIDEO_EXPORT, ARTWORK_DECOMPOSITION, TEXTURED_MESHES,
}

enum class PluginMaturity { INTEGRATED, PLANNED }

/** Implemented by trusted modules compiled into the Studio application. */
interface StudioPlugin {
    val descriptor: StudioPluginDescriptor
}

/** Immutable catalog with deterministic duplicate-ID rejection. */
class StudioPluginRegistry(plugins: Collection<StudioPluginDescriptor>) {
    private val byId: Map<String, StudioPluginDescriptor>

    init {
        val indexed = LinkedHashMap<String, StudioPluginDescriptor>()
        plugins.forEach { plugin ->
            require(indexed.put(plugin.id, plugin) == null) { "Duplicate Studio plugin ID: ${plugin.id}" }
        }
        byId = indexed.toMap()
    }

    fun all(): List<StudioPluginDescriptor> = byId.values.toList()
    fun find(id: String): StudioPluginDescriptor? = byId[id]
    fun inCategory(category: PluginCategory): List<StudioPluginDescriptor> =
        byId.values.filter { it.category == category }
    fun supporting(capability: PluginCapability): List<StudioPluginDescriptor> =
        byId.values.filter { capability in it.capabilities }

    companion object {
        /** Integrated entries describe existing foundations, not separate installable packages. */
        fun builtInCatalog(): StudioPluginRegistry = StudioPluginRegistry(
            listOf(
                StudioPluginDescriptor("studio.asset-sources", "Asset Source Hub",
                    "Search and import attributed visual assets from supported providers.",
                    PluginCategory.ASSET_SOURCES, capabilities = setOf(PluginCapability.ASSET_DISCOVERY),
                    maturity = PluginMaturity.INTEGRATED, worksOffline = false),
                StudioPluginDescriptor("studio.procedural-graphics", "Procedural Graphics",
                    "Create and animate native vector and text graphics.",
                    PluginCategory.VISUALS, capabilities = setOf(PluginCapability.PROCEDURAL_GRAPHICS,
                        PluginCapability.VECTOR_ARTWORK, PluginCapability.TYPOGRAPHY),
                    maturity = PluginMaturity.INTEGRATED, worksOffline = true),
                StudioPluginDescriptor("studio.timeline", "Timeline Toolkit",
                    "Edit tracks, clips, keyframes and animation timing.",
                    PluginCategory.WORKFLOW, capabilities = setOf(PluginCapability.TIMELINE_EDITING),
                    maturity = PluginMaturity.INTEGRATED, worksOffline = true),
                StudioPluginDescriptor("studio.particle-lab", "Particle Lab",
                    "GPU-conscious particle emitters, trails and procedural motion presets.",
                    PluginCategory.VISUALS, capabilities = setOf(PluginCapability.PARTICLE_EFFECTS,
                        PluginCapability.PROCEDURAL_GRAPHICS), maturity = PluginMaturity.INTEGRATED, worksOffline = true),
                StudioPluginDescriptor("studio.character-animation", "Character Animation",
                    "2D rigs, skeletal animation, inverse kinematics, polygon artwork decomposition and textured meshes.",
                    PluginCategory.ANIMATION, capabilities = setOf(PluginCapability.SKELETAL_ANIMATION,
                        PluginCapability.INVERSE_KINEMATICS, PluginCapability.ARTWORK_DECOMPOSITION,
                        PluginCapability.TEXTURED_MESHES), maturity = PluginMaturity.INTEGRATED, worksOffline = true),
                StudioPluginDescriptor("studio.camera-motion", "Camera Motion",
                    "Animated 2D/3D cameras, parallax, pans, zooms and shot presets.",
                    PluginCategory.ANIMATION, capabilities = setOf(PluginCapability.CAMERA_ANIMATION),
                    maturity = PluginMaturity.PLANNED, worksOffline = true),
                StudioPluginDescriptor("studio.3d-workbench", "3D Workbench",
                    "Import 3D models and build scenes with materials, lights and cameras.",
                    PluginCategory.THREE_D, capabilities = setOf(PluginCapability.THREE_D_SCENES),
                    maturity = PluginMaturity.PLANNED, worksOffline = true),
                StudioPluginDescriptor("studio.audio-workbench", "Audio Workbench",
                    "Timeline mixing, waveform tools, cleanup and synchronized sound design.",
                    PluginCategory.AUDIO, capabilities = setOf(PluginCapability.AUDIO_MIXING,
                        PluginCapability.AUDIO_PROCESSING), maturity = PluginMaturity.PLANNED, worksOffline = true),
                StudioPluginDescriptor("studio.audio-workbench", "Audio Workbench",
                    "Import and audition audio, edit clip gain/pan/fades, and use file-backed windowed PCM mixing foundations; synchronized multi-track playback and export integration are still in progress.",
                    PluginCategory.AUDIO, capabilities = setOf(PluginCapability.AUDIO_MIXING,
                        PluginCapability.AUDIO_PROCESSING), maturity = PluginMaturity.INTEGRATED, worksOffline = true),
                StudioPluginDescriptor("studio.video-export", "Video Export",
                    "Render procedural scenes to H.264 MP4 and produce resumable scene-aware segments with verified stream-copy stitching; timeline clip compositing and audio muxing are still in progress.",
                    PluginCategory.WORKFLOW, capabilities = setOf(PluginCapability.VIDEO_EXPORT),
                    maturity = PluginMaturity.INTEGRATED, worksOffline = true),
                StudioPluginDescriptor("studio.ai-assistant", "AI Production Assistant",
                    "Optional local or remote script, storyboard, tagging and pose assistance.",
                    PluginCategory.AI_ASSISTANCE, capabilities = setOf(PluginCapability.AI_ASSISTANCE),
                    maturity = PluginMaturity.PLANNED, worksOffline = false),
            ),
        )
    }
}
