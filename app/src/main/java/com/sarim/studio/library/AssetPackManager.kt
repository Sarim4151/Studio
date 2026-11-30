package com.sarim.studio.library

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Manages offline asset packs, manifest validation, SHA-256 integrity checks,
 * resumable download recovery, favorites, recents, and storage accounting.
 */
class AssetPackManager(private val rootDir: File) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "asset_packs").apply { mkdirs() }) {
        seedBundledStarterManifest(context.applicationContext)
    }

    private val packsDir = File(rootDir, "packs").apply { mkdirs() }
    private val partialDir = File(rootDir, "partial").apply { mkdirs() }
    val starterAudioDir: File = File(rootDir, "starter_audio").apply { mkdirs() }
    private val stateFile = File(rootDir, "library_state.json")
    private val manifestsFile = File(rootDir, "manifests.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        rootDir.mkdirs()
    }

    private fun seedBundledStarterManifest(context: Context) {
        val bundled = runCatching {
            context.assets.open("starter_packs/starter_manifest.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return
        val manifest = runCatching { json.decodeFromString<AssetPackManifest>(bundled) }.getOrNull() ?: return
        if (validateManifest(manifest).isSuccess && listManifests().none { it.packId == manifest.packId }) {
            installPackFromBytes(manifest, bundled.toByteArray(Charsets.UTF_8), verifyPayloadHash = false)
        }
    }

    fun loadState(): LibraryUserState {
        if (!stateFile.isFile) return LibraryUserState()
        return runCatching { json.decodeFromString<LibraryUserState>(stateFile.readText()) }
            .getOrDefault(LibraryUserState())
    }

    private fun saveState(state: LibraryUserState) {
        stateFile.writeText(json.encodeToString(state))
    }

    fun toggleFavorite(assetId: String): LibraryUserState {
        val current = loadState()
        val nextFavs = if (assetId in current.favoriteIds) current.favoriteIds - assetId else current.favoriteIds + assetId
        return current.copy(favoriteIds = nextFavs).also(::saveState)
    }

    fun recordRecent(assetId: String, maxRecents: Int = 25): LibraryUserState {
        val current = loadState()
        val nextRecents = (listOf(assetId) + current.recentIds.filterNot { it == assetId }).take(maxRecents)
        return current.copy(recentIds = nextRecents).also(::saveState)
    }

    fun listManifests(): List<AssetPackManifest> {
        if (!manifestsFile.isFile) return emptyList()
        return runCatching { json.decodeFromString<List<AssetPackManifest>>(manifestsFile.readText()) }
            .getOrDefault(emptyList())
    }

    private fun saveManifests(list: List<AssetPackManifest>) {
        manifestsFile.writeText(json.encodeToString(list))
    }

    fun validateManifest(manifest: AssetPackManifest): Result<AssetPackManifest> = runCatching {
        require(manifest.packId.isNotBlank()) { "Pack ID cannot be blank" }
        require(manifest.title.isNotBlank()) { "Pack title cannot be blank" }
        require(manifest.licenseId.isNotBlank() && !manifest.licenseId.equals("UNKNOWN", ignoreCase = true)) {
            "Pack ${manifest.packId} must declare a valid license"
        }
        require(StudioCompatibility.isCompatible(manifest.minStudioVersion)) {
            "Pack ${manifest.packId} requires Studio v${manifest.minStudioVersion} (current: v${StudioCompatibility.CURRENT_STUDIO_VERSION})"
        }
        require(manifest.assets.isNotEmpty()) { "Pack ${manifest.packId} contains no assets" }
        manifest.assets.forEach { asset ->
            require(asset.id.isNotBlank() && asset.name.isNotBlank()) { "Invalid asset entry in ${manifest.packId}" }
            require(asset.licenseId.isNotBlank()) { "Asset ${asset.id} is missing license metadata" }
        }
        manifest
    }

    fun missingDependencies(manifest: AssetPackManifest): List<String> {
        val installed = loadState().installedPacks
            .filterValues { it.state == PackDownloadState.INSTALLED }
            .keys
        return manifest.dependencies.filterNot { it in installed || it == "studio-core-starter" }
    }

    fun installPackFromBytes(
        manifest: AssetPackManifest,
        payload: ByteArray,
        verifyPayloadHash: Boolean = true,
    ): Result<PackInstallRecord> = runCatching {
        validateManifest(manifest).getOrThrow()
        val existingState = loadState()
        val existingInstall = existingState.installedPacks[manifest.packId]
        if (existingInstall?.state == PackDownloadState.INSTALLED && existingInstall.version == manifest.version) {
            error("Pack ${manifest.packId} v${manifest.version} is already installed")
        }
        val missingDeps = missingDependencies(manifest)
        require(missingDeps.isEmpty()) {
            "Missing required dependency packs: ${missingDeps.joinToString(", ")}"
        }
        if (verifyPayloadHash && manifest.sha256.isNotBlank()) {
            val actualHash = sha256Hex(payload)
            require(actualHash.equals(manifest.sha256, ignoreCase = true)) {
                "Corrupted pack payload: SHA-256 mismatch (expected ${manifest.sha256.take(12)}, got ${actualHash.take(12)})"
            }
        }
        val packFile = File(packsDir, "${manifest.packId}.pack")
        packFile.writeBytes(payload)
        File(partialDir, "${manifest.packId}.part").delete()

        val installedManifest = manifest.copy(
            assets = manifest.assets.map { it.copy(installed = true, packId = manifest.packId) },
        )
        val updatedManifests = listManifests().filterNot { it.packId == manifest.packId } + installedManifest
        saveManifests(updatedManifests)

        val record = PackInstallRecord(
            packId = manifest.packId,
            version = manifest.version,
            state = PackDownloadState.INSTALLED,
            downloadedBytes = payload.size.toLong(),
            totalBytes = payload.size.toLong(),
        )
        saveState(existingState.copy(installedPacks = existingState.installedPacks + (manifest.packId to record)))
        record
    }

    /**
     * Supports resumable downloads via an injectable chunked/Range fetcher.
     * Interrupted transfers persist `.part` bytes and recover seamlessly on retry.
     */
    fun downloadAndInstallResumable(
        manifest: AssetPackManifest,
        rangeFetcher: (offset: Long) -> ByteArray,
    ): Result<PackInstallRecord> {
        validateManifest(manifest).onFailure { return Result.failure(it) }
        val missing = missingDependencies(manifest)
        if (missing.isNotEmpty()) {
            return Result.failure(IllegalStateException("Missing required dependency packs: ${missing.joinToString(", ")}"))
        }
        val partFile = File(partialDir, "${manifest.packId}.part")
        val existingOffset = if (partFile.isFile) partFile.length() else 0L
        return try {
            val chunk = rangeFetcher(existingOffset)
            if (existingOffset > 0L) {
                partFile.appendBytes(chunk)
            } else {
                partFile.writeBytes(chunk)
            }
            val fullPayload = partFile.readBytes()
            installPackFromBytes(manifest, fullPayload, verifyPayloadHash = manifest.sha256.isNotBlank())
        } catch (err: Throwable) {
            val bytesSoFar = if (partFile.isFile) partFile.length() else 0L
            val state = loadState()
            val interrupted = PackInstallRecord(
                packId = manifest.packId,
                version = manifest.version,
                state = PackDownloadState.INTERRUPTED,
                downloadedBytes = bytesSoFar,
                totalBytes = manifest.totalBytes.coerceAtLeast(bytesSoFar),
                lastError = err.message ?: "Download interrupted",
            )
            saveState(state.copy(installedPacks = state.installedPacks + (manifest.packId to interrupted)))
            Result.failure(err)
        }
    }

    fun removePack(packId: String, referencedAssetIds: Set<String> = emptySet()): Result<Unit> = runCatching {
        val manifest = listManifests().firstOrNull { it.packId == packId }
        if (manifest != null) {
            val inUse = manifest.assets.any { it.id in referencedAssetIds || it.externalAssetId in referencedAssetIds }
            require(!inUse) { "Cannot remove pack '$packId': one or more assets are used by a saved project." }
        }
        File(packsDir, "$packId.pack").delete()
        File(partialDir, "$packId.part").delete()
        saveManifests(listManifests().filterNot { it.packId == packId })
        val state = loadState()
        saveState(state.copy(installedPacks = state.installedPacks - packId))
    }

    fun listInstalledPackAssets(): List<LibraryAssetMetadata> =
        listManifests().flatMap { it.assets }

    fun ensureStarterAudioAssets(): List<LibraryAssetMetadata> =
        StarterAudioSynth.StarterSoundKind.entries.map { kind ->
            val generated = StarterAudioSynth.ensureGenerated(starterAudioDir, kind)
            LibraryAssetMetadata(
                id = kind.assetId,
                name = kind.title,
                category = kind.category,
                subcategory = kind.subcategory,
                description = kind.description,
                tags = listOf("audio", kind.subcategory.lowercase(), "cc0", "starter"),
                creator = "Sarim Studio Synth",
                sourceUrl = "https://github.com/Sarim4151/Studio",
                licenseId = "CC0-1.0",
                licenseTerms = "CC0 1.0 Universal Public Domain Dedication.",
                attributionText = "Synthesized CC0 starter audio by Sarim Studio",
                version = "1.0.0",
                fileFormat = "wav",
                sha256 = generated.sha256,
                byteSize = generated.byteSize,
                bundled = true,
                installed = true,
                packId = "studio-audio-starter",
                supportedParams = listOf(AssetParamKey.SPEED, AssetParamKey.SCALE),
                accentHex = if (kind.category == LibraryCategory.LICENSED_MUSIC) 0xFF7B61FF else 0xFF4EAA91,
                previewKind = AssetPreviewKind.AUDIO_WAVEFORM,
                localRelativePath = generated.file.absolutePath,
                durationMs = generated.durationMs,
            )
        }

    fun storageSummary(importedMediaBytes: Long = 0L, protectedAssetCount: Int = 0): LibraryStorageSummary {
        val packBytes = packsDir.listFiles().orEmpty().sumOf { it.length() } +
            starterAudioDir.listFiles().orEmpty().sumOf { it.length() }
        val installedCount = loadState().installedPacks.values.count { it.state == PackDownloadState.INSTALLED }
        return LibraryStorageSummary(
            totalPackBytes = packBytes,
            importedMediaBytes = importedMediaBytes.coerceAtLeast(0L),
            installedPackCount = installedCount,
            protectedAssetCount = protectedAssetCount,
        )
    }

    companion object {
        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
