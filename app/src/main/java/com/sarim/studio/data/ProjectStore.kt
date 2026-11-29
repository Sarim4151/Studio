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

    suspend fun create(title: String): StudioProject {
        val project = StudioProject(title = title.trim().ifBlank { "Untitled Project" })
        save(project)
        return project
    }
}
