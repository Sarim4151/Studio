package com.sarim.studio.data

import android.content.Context
import android.system.Os
import com.sarim.studio.model.StudioProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

class ProjectStore(context: Context) {
    private val directory = File(context.filesDir, "projects").apply { mkdirs() }
    private val autosaveDirectory = File(context.filesDir, "autosave").apply { mkdirs() }
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun listProjects(): List<StudioProject> = withContext(Dispatchers.IO) {
        directory.listFiles { file -> file.extension == "studio" }
            .orEmpty()
            .mapNotNull { file ->
                runCatching { json.decodeFromString<StudioProject>(file.readText()) }.getOrNull()
            }
            .sortedByDescending(StudioProject::createdAtEpochMs)
    }

    suspend fun save(project: StudioProject) = withContext(Dispatchers.IO) {
        ProjectAssetReferenceGuard.withProjectWriteLock {
            val destination = File(directory, "${project.id}.studio")
            val temporary = File(directory, "${project.id}.studio.tmp")
            temporary.writeText(json.encodeToString(StudioProject.serializer(), project))
            Os.rename(temporary.absolutePath, destination.absolutePath)
        }
    }

    /** Writes an atomic crash-recovery autosave snapshot without overwriting the main project file. */
    suspend fun saveAutosave(project: StudioProject) = withContext(Dispatchers.IO) {
        val destination = File(autosaveDirectory, "${project.id}.autosave.studio")
        val temporary = File(autosaveDirectory, "${project.id}.autosave.studio.tmp")
        temporary.writeText(json.encodeToString(StudioProject.serializer(), project))
        Os.rename(temporary.absolutePath, destination.absolutePath)
    }

    suspend fun loadAutosave(projectId: String): StudioProject? = withContext(Dispatchers.IO) {
        val file = File(autosaveDirectory, "$projectId.autosave.studio")
        if (!file.isFile) return@withContext null
        runCatching { json.decodeFromString<StudioProject>(file.readText()) }.getOrNull()
    }

    suspend fun clearAutosave(projectId: String) = withContext(Dispatchers.IO) {
        File(autosaveDirectory, "$projectId.autosave.studio").delete()
        File(autosaveDirectory, "$projectId.autosave.studio.tmp").delete()
    }

    fun hasAutosave(projectId: String): Boolean =
        File(autosaveDirectory, "$projectId.autosave.studio").isFile

    suspend fun create(title: String): StudioProject {
        val project = StudioProject(title = title.trim().ifBlank { "Untitled Project" })
        save(project)
        return project
    }
}
