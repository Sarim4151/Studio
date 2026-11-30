package com.sarim.studio.library

import kotlinx.serialization.Serializable

@Serializable
enum class LibraryCategory(val label: String, val group: String) {
    TRANSITIONS("Transitions", "Effects & Transitions"),
    VIDEO_EFFECTS("Video Effects", "Effects & Transitions"),
    ANIMATION_PRESETS("Animation Presets", "Motion & Animation"),
    MOTION_GRAPHICS("Motion Graphics", "Motion & Animation"),
    ANIMATED_TITLES("Animated Titles", "Typography"),
    LOWER_THIRDS("Lower Thirds", "Typography"),
    TEXT_STYLES("Text Styles", "Typography"),
    STICKERS_ICONS("Stickers & Icons", "Graphics"),
    SHAPES_DIAGRAMS("Shapes & Diagrams", "Graphics"),
    BACKGROUNDS_TEXTURES("Backgrounds & Textures", "Graphics"),
    CHARACTER_RIGS("Character Rigs", "Characters"),
    CHARACTER_MOTION_CLIPS("Character Motion Clips", "Characters"),
    PARTICLES_VFX("Particles & VFX", "Effects & Transitions"),
    MASKS_OVERLAYS("Masks & Overlays", "Compositing"),
    LUTS_COLOR_PRESETS("LUTs & Color Presets", "Color"),
    SOUND_EFFECTS("Sound Effects", "Audio"),
    LICENSED_MUSIC("Licensed Music", "Audio"),
    SCENE_TEMPLATES("Scene Templates", "Templates"),
    CUSTOM_PACKS("Custom & Imported", "Packs"),
}

@Serializable
enum class AssetPreviewKind {
    COLOR_SWATCH, TRANSITION_SWEEP, MOTION_CURVE, TYPOGRAPHY, SHAPE_VECTOR,
    PARTICLE_BURST, CHARACTER_RIG, AUDIO_WAVEFORM, MEDIA_THUMBNAIL, TEMPLATE_LAYOUT
}

@Serializable
enum class AssetParamKey {
    DURATION_SECONDS, INTENSITY, DIRECTION, COLOR_HEX, CUSTOM_TEXT, SPEED, SCALE
}

@Serializable
data class AssetApplyParams(
    val durationSeconds: Float = 0.5f,
    val intensity: Float = 0.7f,
    val direction: String = "LEFT",
    val colorHex: Long = 0xFF7B61FF,
    val customText: String = "",
    val speed: Float = 1f,
    val scale: Float = 1f,
) {
    init {
        require(durationSeconds.isFinite() && durationSeconds in 0.05f..30f)
        require(intensity.isFinite() && intensity in 0f..1f)
        require(speed.isFinite() && speed in 0.1f..4f)
        require(scale.isFinite() && scale in 0.1f..4f)
    }
}

@Serializable
data class LibraryAssetMetadata(
    val id: String,
    val name: String,
    val category: LibraryCategory,
    val subcategory: String = "General",
    val description: String = "",
    val tags: List<String> = emptyList(),
    val creator: String = "Sarim Studio",
    val sourceUrl: String = "https://github.com/Sarim4151/Studio",
    val licenseId: String = "Apache-2.0",
    val licenseTerms: String = "Original Studio built-in asset; free for personal and commercial video projects.",
    val attributionText: String = "Created for Sarim Studio (Apache-2.0)",
    val version: String = "1.0.0",
    val fileFormat: String = "studio-preset",
    val dependencies: List<String> = emptyList(),
    val minStudioVersion: Int = 5,
    val sha256: String = "",
    val byteSize: Long = 0L,
    val bundled: Boolean = true,
    val installed: Boolean = true,
    val packId: String = "studio-core-starter",
    val supportedParams: List<AssetParamKey> = emptyList(),
    val accentHex: Long = 0xFF7B61FF,
    val previewKind: AssetPreviewKind = AssetPreviewKind.SHAPE_VECTOR,
    val localRelativePath: String = "",
    val externalAssetId: String? = null,
    val durationMs: Long = 0L,
)

@Serializable
enum class PackDownloadState {
    NOT_INSTALLED, DOWNLOADING, PAUSED, INTERRUPTED, INSTALLED, CORRUPTED, INCOMPATIBLE
}

@Serializable
data class AssetPackManifest(
    val packId: String,
    val title: String,
    val description: String = "",
    val version: String = "1.0.0",
    val minStudioVersion: Int = 5,
    val creator: String = "Sarim Studio",
    val sourceUrl: String = "https://github.com/Sarim4151/Studio",
    val licenseId: String = "CC0-1.0",
    val licenseTerms: String = "CC0 1.0 Universal Public Domain Dedication.",
    val attributionText: String = "Studio Starter Pack (CC0-1.0)",
    val sha256: String = "",
    val totalBytes: Long = 0L,
    val dependencies: List<String> = emptyList(),
    val downloadUrl: String = "",
    val bundled: Boolean = true,
    val assets: List<LibraryAssetMetadata> = emptyList(),
)

@Serializable
data class PackInstallRecord(
    val packId: String,
    val version: String,
    val state: PackDownloadState,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val installedAtEpochMs: Long = System.currentTimeMillis(),
    val lastError: String = "",
)

@Serializable
data class LibraryUserState(
    val favoriteIds: Set<String> = emptySet(),
    val recentIds: List<String> = emptyList(),
    val installedPacks: Map<String, PackInstallRecord> = emptyMap(),
)

data class LibraryFilterQuery(
    val searchQuery: String = "",
    val category: LibraryCategory? = null,
    val subcategory: String? = null,
    val installedOnly: Boolean = false,
    val favoritesOnly: Boolean = false,
    val recentsOnly: Boolean = false,
    val licenseFilter: String? = null,
)

data class LibraryStorageSummary(
    val totalPackBytes: Long,
    val importedMediaBytes: Long,
    val installedPackCount: Int,
    val protectedAssetCount: Int,
) {
    val totalBytes: Long get() = totalPackBytes + importedMediaBytes
}

object StudioCompatibility {
    const val CURRENT_STUDIO_VERSION = 5
    fun isCompatible(minVersion: Int): Boolean = minVersion in 1..CURRENT_STUDIO_VERSION
}
