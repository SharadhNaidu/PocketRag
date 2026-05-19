package com.pocketrag.core.ai

import android.content.Context
import java.io.File

/**
 * Discovers `.task` model files available on the device.
 *
 * Scan order (no permissions required):
 * 1. `/data/local/tmp/` — adb-pushed models (the original deployment path).
 * 2. App-private external dir: `Android/data/com.pocketrag.app/files/models/` —
 *    users can drop files here via any file manager without storage permissions.
 * 3. App-private internal: `filesDir/models/` — for in-app downloads later.
 */
object ModelDiscovery {

    data class ModelInfo(
        val path: String,
        val displayName: String,
        val sizeBytes: Long,
        val source: String,
    )

    private val ADB_DIR = File("/data/local/tmp")

    fun scan(context: Context): List<ModelInfo> {
        val results = mutableListOf<ModelInfo>()

        // 1. adb push location. Note: /data/local/tmp is mode 711 (owned by shell), so
        // listFiles() returns null for an unprivileged app even though individual files
        // pushed via `adb push` are world-readable. We probe the canonical
        // /data/local/tmp/gemma3.task path explicitly so adb-pushed models still appear.
        results += scanDirectory(ADB_DIR, source = "adb push")
        results += probeKnownAdbPaths()

        // 2. App-private external — visible in any file manager under Android/data/<pkg>/files.
        context.getExternalFilesDir("models")?.let { dir ->
            if (!dir.exists()) dir.mkdirs()
            results += scanDirectory(dir, source = "App external")
        }

        // 3. App-private internal — for in-app downloads.
        val internal = File(context.filesDir, "models")
        if (!internal.exists()) internal.mkdirs()
        results += scanDirectory(internal, source = "App internal")

        return results.distinctBy { it.path }
    }

    /**
     * /data/local/tmp can't be listed by the app, but specific known files inside it can
     * be opened. Probe the names we care about so the picker still shows them.
     */
    private fun probeKnownAdbPaths(): List<ModelInfo> {
        val candidates = listOf(
            "gemma3.task",
            "gemma3n-e2b.task",
            "gemma3n-e2b-int4.task",
            "gemma2-2b.task",
            "gemma2-2b-int4.task",
            "gemma3-1b.task",
            "gemma3-1b-int4.task",
            "phi35-mini.task",
            "phi35-mini-int4.task",
            "falcon-rw-1b.task",
            "model.task",
        )
        return candidates.mapNotNull { name ->
            val f = File(ADB_DIR, name)
            if (f.exists() && f.canRead() && f.length() > 0) {
                ModelInfo(
                    path = f.absolutePath,
                    displayName = f.name,
                    sizeBytes = f.length(),
                    source = "adb push",
                )
            } else null
        }
    }

    private fun scanDirectory(dir: File, source: String): List<ModelInfo> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".task", ignoreCase = true) }
            ?: return emptyList()
        return files.map { f ->
            ModelInfo(
                path = f.absolutePath,
                displayName = f.name,
                sizeBytes = f.length(),
                source = source,
            )
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "—"
        val gb = bytes / 1_073_741_824.0
        if (gb >= 1.0) return "%.2f GB".format(gb)
        val mb = bytes / 1_048_576.0
        if (mb >= 1.0) return "%.0f MB".format(mb)
        val kb = bytes / 1024.0
        return "%.0f KB".format(kb)
    }
}
