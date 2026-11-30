package com.sarim.studio.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID

/**
 * Built-in Production & 2D Animation Playbook + Local Reference Library (RAG) for Gemini Director.
 * Grounds Gemini's planning in classic 2D animation principles, cinematography, and user-imported
 * .txt/.md style guides and production manuals without requiring on-device model training.
 */
object AnimationProductionPlaybook {
    val compactPlaybookPrompt: String = """
        PRODUCTION & 2D ANIMATION PLAYBOOK:
        1. Visual Storytelling & Pacing: Hook viewers in the first 3 seconds; vary shot lengths (2.5s-6s) and transition smoothly between wide establishing visuals, medium explanations, and close-up details.
        2. 12 Principles of 2D Animation: Apply anticipation before major motion, ease-in/ease-out curves instead of linear jumps, secondary follow-through on limbs/hair/particles, clear silhouette staging, and arcs on motion paths.
        3. Per-Scene Modality Selection: Use real video/photo footage for real-world places/space/nature; use 2D rigged characters with lip-sync for hosts/mascots/creatures; use animated bar charts/counters/diagrams for numbers and comparisons; use frame-by-frame sketches for custom trajectories or organic motion.
        4. Typography & Framing: Keep lower-third titles crisp and brief (<= 6 words), keep captions centered at the bottom without overlapping titles, and leave breathing room around subjects.
        5. Audio & Lip-Sync: Keep background music ducked beneath narration/captions and align visual beat changes to sentence boundaries.
    """.trimIndent()
}

class ReferenceKnowledgeStore(private val rootDir: File) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "knowledge").apply { mkdirs() }) {
        seedBundledAssetsIfMissing(context.applicationContext)
    }

    private fun seedBundledAssetsIfMissing(context: Context) {
        val assetNames = runCatching { context.assets.list("knowledge").orEmpty().toList() }.getOrDefault(emptyList())
        for (name in assetNames) {
            if (!name.endsWith(".md", ignoreCase = true) && !name.endsWith(".txt", ignoreCase = true)) continue
            val dest = File(rootDir, name)
            if (dest.exists()) continue
            runCatching {
                context.assets.open("knowledge/$name").use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }

    private val resolverContext: Context? = null

    init {
        rootDir.mkdirs()
    }

    fun listDocuments(): List<File> =
        rootDir.listFiles { f -> f.isFile && (f.extension.equals("txt", true) || f.extension.equals("md", true)) }
            .orEmpty()
            .sortedBy { it.name.lowercase() }

    fun saveTextDocument(title: String, content: String): File {
        val safeName = title.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_').ifBlank { "guide_${UUID.randomUUID()}" }
        val fileName = if (safeName.endsWith(".txt", true) || safeName.endsWith(".md", true)) safeName else "$safeName.md"
        val dest = File(rootDir, fileName)
        dest.writeText(content.take(250_000))
        return dest
    }

    fun importFromUri(context: Context, uri: Uri): File {
        val resolver = context.contentResolver
        val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "reference_${System.currentTimeMillis()}.txt"
        val text = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Could not read selected reference file")
        require(text.isNotBlank()) { "Selected reference file is empty" }
        return saveTextDocument(displayName, text)
    }

    fun retrieveRelevantExcerpts(query: String, maxChars: Int = 1800): String {
        val docs = listDocuments()
        if (docs.isEmpty()) return ""
        val queryTokens = query.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .toSet()

        val scoredChunks = docs.flatMap { file ->
            file.readText()
                .split(Regex("\\r?\\n\\s*\\r?\\n"))
                .map { it.trim() }
                .filter { it.length >= 20 }
                .map { chunk ->
                    val lower = chunk.lowercase()
                    val hits = if (queryTokens.isEmpty()) 1 else queryTokens.count { it in lower }
                    Triple(file.name, hits, chunk.take(450))
                }
        }
        val selected = scoredChunks
            .sortedByDescending { it.second }
            .filter { it.second > 0 || queryTokens.isEmpty() }
            .ifEmpty { scoredChunks.take(2) }

        val out = StringBuilder()
        for ((name, _, chunk) in selected) {
            val block = "[$name] $chunk\n"
            if (out.length + block.length > maxChars) break
            out.append(block)
        }
        return out.toString().trim()
    }
}
