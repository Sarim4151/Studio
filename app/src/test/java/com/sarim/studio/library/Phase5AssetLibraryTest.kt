package com.sarim.studio.library

import com.sarim.studio.data.AssetLibraryPolicy
import com.sarim.studio.data.ProjectEditHistory
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.ClipVisualEffectType
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase5AssetLibraryTest {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    private fun sampleScene(): StudioScene {
        val layer = StudioLayer(id = "layer-v1", name = "Video", kind = LayerKind.VIDEO)
        val clip = TimelineClip(id = "clip-v1", layerId = layer.id, startFrame = 0, durationFrames = 72)
        val track = TimelineTrack(id = "track-v1", name = "Video 1", kind = TimelineTrackKind.VIDEO, clips = listOf(clip))
        return StudioScene(id = "scene-1", title = "Audit Scene", durationFrames = 120, layers = listOf(layer), tracks = listOf(track))
    }

    @Test
    fun searchCategorizationFavoritesRecentsAndAiRecommendationWork() {
        val tempDir = File.createTempFile("p5_lib", "").apply { delete(); mkdirs() }
        try {
            val manager = AssetPackManager(tempDir)
            val catalog = UnifiedAssetRegistry.collectCatalog(manager)
            assertTrue(catalog.size >= 75)
            assertTrue(catalog.any { it.category == LibraryCategory.SOUND_EFFECTS })
            assertTrue(catalog.any { it.category == LibraryCategory.LICENSED_MUSIC })
            assertTrue(catalog.any { it.category == LibraryCategory.CHARACTER_RIGS })
            assertTrue(catalog.any { it.category == LibraryCategory.CHARACTER_MOTION_CLIPS })
            assertTrue(catalog.any { it.category == LibraryCategory.LUTS_COLOR_PRESETS })

            val glitchResults = UnifiedAssetRegistry.filterCatalog(
                catalog,
                LibraryFilterQuery(searchQuery = "glitch"),
            )
            assertTrue(glitchResults.any { it.id == "vfx_glitch" })
            assertTrue(glitchResults.any { it.id == "tr_glitch_cut" })

            manager.toggleFavorite("lut_mythic_gold")
            val state = manager.recordRecent("vfx_glitch")
            val favs = UnifiedAssetRegistry.filterCatalog(catalog, LibraryFilterQuery(favoritesOnly = true), state)
            assertEquals(listOf("lut_mythic_gold"), favs.map { it.id })
            val recents = UnifiedAssetRegistry.filterCatalog(catalog, LibraryFilterQuery(recentsOnly = true), state)
            assertEquals(listOf("vfx_glitch"), recents.map { it.id })

            val recs = AssetRecommendationIndex.recommendInstalledAssets(catalog, "mythology gold embers")
            assertTrue(recs.isNotEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun starterAudioSynthGeneratesValidOfflineWavFiles() {
        val tempDir = File.createTempFile("p5_audio", "").apply { delete(); mkdirs() }
        try {
            val manager = AssetPackManager(tempDir)
            val audioAssets = manager.ensureStarterAudioAssets()
            assertEquals(StarterAudioSynth.StarterSoundKind.entries.size, audioAssets.size)
            audioAssets.forEach { asset ->
                val f = File(asset.localRelativePath)
                assertTrue(f.isFile)
                val header = f.readBytes().take(4).toByteArray().decodeToString()
                assertEquals("RIFF", header)
                assertEquals("CC0-1.0", asset.licenseId)
                assertTrue(asset.attributionText.isNotBlank())
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun manifestValidationDuplicateDetectionIntegrityAndDependencyRecoveryWork() {
        val tempDir = File.createTempFile("p5_packs", "").apply { delete(); mkdirs() }
        try {
            val manager = AssetPackManager(tempDir)
            val payload = "pack-binary-content-v1".toByteArray()
            val sha = AssetPackManager.sha256Hex(payload)

            // Reject UNKNOWN license
            val badLicense = AssetPackManifest(
                packId = "bad-pack",
                title = "Bad",
                licenseId = "UNKNOWN",
                assets = listOf(LibraryAssetMetadata("a1", "A1", LibraryCategory.VIDEO_EFFECTS)),
            )
            assertTrue(manager.validateManifest(badLicense).isFailure)

            // Reject incompatible Studio version
            val futurePack = badLicense.copy(licenseId = "CC0-1.0", minStudioVersion = 99)
            assertTrue(manager.validateManifest(futurePack).isFailure)

            // Missing dependency blocks install until dependency is installed
            val dependentPack = AssetPackManifest(
                packId = "child-pack",
                title = "Child Pack",
                licenseId = "CC0-1.0",
                sha256 = sha,
                dependencies = listOf("base-pack"),
                assets = listOf(LibraryAssetMetadata("child_fx", "Child FX", LibraryCategory.VIDEO_EFFECTS, licenseId = "CC0-1.0")),
            )
            assertTrue(manager.installPackFromBytes(dependentPack, payload).isFailure)

            // Corrupted SHA-256 rejected
            val basePack = AssetPackManifest(
                packId = "base-pack",
                title = "Base Pack",
                licenseId = "CC0-1.0",
                sha256 = sha,
                assets = listOf(LibraryAssetMetadata("base_fx", "Base FX", LibraryCategory.VIDEO_EFFECTS, licenseId = "CC0-1.0")),
            )
            assertTrue(manager.installPackFromBytes(basePack, "tampered".toByteArray()).isFailure)

            // Valid install succeeds, duplicate install rejected
            assertTrue(manager.installPackFromBytes(basePack, payload).isSuccess)
            assertTrue(manager.installPackFromBytes(basePack, payload).isFailure)

            // Dependency recovery: child-pack now installs cleanly
            assertTrue(manager.installPackFromBytes(dependentPack, payload).isSuccess)
            assertTrue(manager.listInstalledPackAssets().any { it.id == "child_fx" })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun downloadInterruptionResumesFromPartialOffsetAndRecovers() {
        val tempDir = File.createTempFile("p5_resume", "").apply { delete(); mkdirs() }
        try {
            val manager = AssetPackManager(tempDir)
            val fullPayload = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray()
            val manifest = AssetPackManifest(
                packId = "resumable-pack",
                title = "Resumable Pack",
                licenseId = "CC0-1.0",
                sha256 = AssetPackManager.sha256Hex(fullPayload),
                totalBytes = fullPayload.size.toLong(),
                assets = listOf(LibraryAssetMetadata("res_1", "Resumable Asset", LibraryCategory.MOTION_GRAPHICS, licenseId = "CC0-1.0")),
            )

            // First attempt writes partial bytes then drops connection
            val partFile = File(tempDir, "partial/resumable-pack.part")
            val firstAttempt = manager.downloadAndInstallResumable(manifest) { offset ->
                assertEquals(0L, offset)
                partFile.writeBytes(fullPayload.copyOfRange(0, 10))
                throw RuntimeException("Simulated network drop")
            }
            assertTrue(firstAttempt.isFailure)
            assertEquals(PackDownloadState.INTERRUPTED, manager.loadState().installedPacks["resumable-pack"]?.state)

            // Retry resumes from offset 10 and completes SHA-256 verification
            val retry = manager.downloadAndInstallResumable(manifest) { offset ->
                assertEquals(10L, offset)
                fullPayload.copyOfRange(offset.toInt(), fullPayload.size)
            }
            assertTrue(retry.isSuccess)
            assertEquals(PackDownloadState.INSTALLED, retry.getOrNull()?.state)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun largePackAndStorageProtectionAgainstReferencedProjectAssetsWork() {
        val tempDir = File.createTempFile("p5_storage", "").apply { delete(); mkdirs() }
        try {
            val manager = AssetPackManager(tempDir)
            val largeAssets = (1..120).map { idx ->
                LibraryAssetMetadata("bulk_$idx", "Bulk Asset $idx", LibraryCategory.SHAPES_DIAGRAMS, licenseId = "CC0-1.0")
            }
            val payload = ByteArray(64_000) { (it % 127).toByte() }
            val pack = AssetPackManifest(
                packId = "large-pack",
                title = "Large 120-Asset Pack",
                licenseId = "CC0-1.0",
                sha256 = AssetPackManager.sha256Hex(payload),
                assets = largeAssets,
            )
            assertTrue(manager.installPackFromBytes(pack, payload).isSuccess)
            val summary = manager.storageSummary()
            assertTrue(summary.totalPackBytes >= 64_000L)

            // Simulate a saved project referencing "bulk_1"
            val project = StudioProject(
                title = "Protected Project",
                scenes = listOf(
                    sampleScene().copy(
                        tracks = listOf(
                            TimelineTrack(
                                name = "V",
                                kind = TimelineTrackKind.VIDEO,
                                clips = listOf(TimelineClip(layerId = "layer-v1", assetId = "bulk_1")),
                            ),
                        ),
                    ),
                ),
            )
            val referenced = AssetLibraryPolicy.collectReferencedAssetIds(listOf(project))
            assertTrue(manager.removePack("large-pack", referenced).isFailure)
            assertTrue(manager.removePack("large-pack", emptySet()).isSuccess)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun transitionsEffectsLutsParticlesRigsAudioReplaceUndoRedoAndPersistenceWork() {
        val tempDir = File.createTempFile("p5_apply", "").apply { delete(); mkdirs() }
        try {
            val manager = AssetPackManager(tempDir)
            val catalog = UnifiedAssetRegistry.collectCatalog(manager)
            var scene = sampleScene()
            var project = StudioProject(title = "Phase 5 Edit", scenes = listOf(scene))
            var history = ProjectEditHistory()

            fun commitScene(nextScene: StudioScene) {
                val nextProject = project.copy(scenes = listOf(nextScene))
                history = history.record(project, nextProject)
                project = nextProject
                scene = nextScene
            }

            // 1. Transition with custom duration
            val circleTr = catalog.first { it.id == "tr_circle_reveal" }
            val (s1, _) = UnifiedAssetRegistry.applyAsset(scene, circleTr, "track-v1", "clip-v1", 0, 24, AssetApplyParams(durationSeconds = 1.0f))
            commitScene(s1)
            assertEquals(ClipTransitionType.CIRCLE_REVEAL, scene.tracks.first().clips.first().transitionIn.type)
            assertEquals(24, scene.tracks.first().clips.first().transitionIn.durationFrames)

            // 2. Video effect + LUT
            val glitchVfx = catalog.first { it.id == "vfx_glitch" }
            val (s2, _) = UnifiedAssetRegistry.applyAsset(scene, glitchVfx, "track-v1", "clip-v1", 0, 24, AssetApplyParams(intensity = 0.85f))
            commitScene(s2)
            assertEquals(ClipVisualEffectType.GLITCH, scene.tracks.first().clips.first().visualEffect.type)

            val mythicLut = catalog.first { it.id == "lut_mythic_gold" }
            val (s3, _) = UnifiedAssetRegistry.applyAsset(scene, mythicLut, "track-v1", "clip-v1", 0, 24)
            commitScene(s3)
            assertEquals("MYTHIC_GOLD", scene.tracks.first().clips.first().colorGrade.preset)

            // 3. Particles, Character Rig, Motion Clip, Audio SFX
            val sparks = catalog.first { it.id == "pt_sparks" }
            val (s4, _) = UnifiedAssetRegistry.applyAsset(scene, sparks, null, null, 12, 24)
            commitScene(s4)
            assertEquals(1, scene.particleEmitters.size)

            val motionClip = catalog.first { it.id == "cm_present_bounce" }
            val (s5, _) = UnifiedAssetRegistry.applyAsset(scene, motionClip, null, null, 0, 24)
            commitScene(s5)
            assertTrue(scene.characterRigs.isNotEmpty())
            assertTrue(scene.characterRigs.first().rootMotionKeyframes.isNotEmpty())

            val whoosh = catalog.first { it.id == "sfx_whoosh" }
            val (s6, _) = UnifiedAssetRegistry.applyAsset(scene, whoosh, null, null, 24, 24)
            commitScene(s6)
            val audioTrack = scene.tracks.first { it.kind == TimelineTrackKind.AUDIO }
            assertEquals(1, audioTrack.clips.size)

            // 4. Asset replacement
            val impact = catalog.first { it.id == "sfx_impact" }
            val (s7, _) = UnifiedAssetRegistry.replaceClipAsset(scene, audioTrack.id, audioTrack.clips.first().id, impact, 24)
            commitScene(s7)
            assertEquals("sfx_impact", scene.tracks.first { it.kind == TimelineTrackKind.AUDIO }.clips.first().assetId)

            // 5. Undo & Redo
            val (hUndo, undone) = history.undo(project)
            assertEquals("sfx_whoosh", undone.scenes.first().tracks.first { it.kind == TimelineTrackKind.AUDIO }.clips.first().assetId)
            val (_, redone) = hUndo.redo(undone)
            assertEquals("sfx_impact", redone.scenes.first().tracks.first { it.kind == TimelineTrackKind.AUDIO }.clips.first().assetId)

            // 6. Project persistence JSON roundtrip
            val encoded = json.encodeToString(project)
            val decoded = json.decodeFromString<StudioProject>(encoded)
            assertNotNull(decoded)
            assertEquals("MYTHIC_GOLD", decoded.scenes.first().tracks.first().clips.first().colorGrade.preset)
            assertFalse(decoded.scenes.first().particleEmitters.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
