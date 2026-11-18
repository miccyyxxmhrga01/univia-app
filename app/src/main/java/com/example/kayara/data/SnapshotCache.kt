package com.example.kayara.data

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/** Disposable, user-scoped display data. Disk access belongs on the cache executor. */
internal class SnapshotCache(
    private val directory: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAgeMillis: Long = 7 * 24 * 60 * 60 * 1000L,
    private val maxBytes: Long = 32 * 1024 * 1024L,
    private val maxEntries: Int = 256
) {
    private val revision = AtomicLong()
    private var clearedRevision = 0L
    private var clearAll = false
    private val changedPaths = mutableSetOf<String>()
    private data class MemoryEntry(val key: String, val payload: String, val savedAt: Long)
    private val memory = LinkedHashMap<String, MemoryEntry>(16, .75f, true)

    fun revision(): Long = revision.get()

    /** Invalidate immediately without doing disk IO on the caller's thread. */
    @Synchronized fun invalidate() {
        memory.clear()
        clearAll = true
        changedPaths.clear()
        revision.incrementAndGet()
    }

    /** A like, edit or dismissal must not discard every unrelated screen. */
    @Synchronized fun invalidatePaths(paths: Set<String>) {
        changedPaths.addAll(paths)
        memory.entries.removeAll { affected(it.value.key, paths) }
        revision.incrementAndGet()
    }

    @Synchronized fun flushInvalidations() { runCatching { clearIfNeeded() } }

    /** No filesystem access: warm navigation can render before the next frame. */
    @Synchronized fun peek(userId: String, key: String): String? {
        if (userId.isBlank()) return null
        val id = entry(userId, key).name
        val saved = memory[id] ?: return null
        if (!validAge(saved.savedAt)) { memory.remove(id); return null }
        return saved.payload
    }

    @Synchronized fun read(userId: String, key: String): String? {
        if (userId.isBlank()) return null
        peek(userId, key)?.let { return it }
        return runCatching {
            clearIfNeeded()
            val file = entry(userId, key)
            if (!file.isFile) return null
            if (file.length() > maxBytes) {
                file.delete()
                return null
            }
            val saved = JSONObject(file.readText())
            val savedAt = saved.getLong("saved_at")
            if (!validAge(savedAt)) {
                file.delete()
                return null
            }
            saved.getString("payload").also { remember(file.name, key, it, savedAt) }
        }.getOrNull()
    }

    @Synchronized fun write(userId: String, key: String, payload: String, expectedRevision: Long) {
        if (userId.isBlank() || revision.get() != expectedRevision) return
        runCatching {
            clearIfNeeded()
            if (revision.get() != expectedRevision) return
            directory.mkdirs()
            val file = entry(userId, key)
            val savedAt = clock()
            val bytes = JSONObject().put("saved_at", savedAt).put("key", key).put("payload", payload)
                .toString().toByteArray(Charsets.UTF_8)
            if (bytes.size > maxBytes / 2) {
                file.delete()
                memory.remove(file.name)
                return
            }
            // Readers share this lock; an interrupted write is treated as a cache miss.
            file.writeBytes(bytes)
            file.setLastModified(savedAt)
            remember(file.name, key, payload, savedAt)
            val files = directory.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }.orEmpty()
            var size = files.sumOf { it.length() }
            var count = files.size
            for (oldest in files) {
                if (size <= maxBytes && count <= maxEntries) break
                val length = oldest.length()
                if (oldest.delete()) { size -= length; count--; memory.remove(oldest.name) }
            }
        }
    }

    private fun clearIfNeeded() {
        val currentRevision = revision.get()
        if (clearedRevision != currentRevision) {
            // Only our own flat cache directory; never recurse into other app files.
            directory.listFiles()?.filter { it.isFile }?.forEach { file ->
                if (clearAll || runCatching {
                    affected(JSONObject(file.readText()).optString("key"), changedPaths)
                }.getOrDefault(true)) file.delete()
            }
            clearAll = false
            changedPaths.clear()
            clearedRevision = currentRevision
        }
    }

    private fun validAge(savedAt: Long) = (clock() - savedAt).let { it >= 0 && it < maxAgeMillis }

    private fun remember(id: String, key: String, payload: String, savedAt: Long) {
        memory[id] = MemoryEntry(key, payload, savedAt)
        var bytes = memory.values.sumOf { it.payload.length.toLong() * 2 }
        val iterator = memory.entries.iterator()
        while ((memory.size > minOf(maxEntries, 64) || bytes > minOf(maxBytes, 4 * 1024 * 1024L)) && iterator.hasNext()) {
            bytes -= iterator.next().value.payload.length.toLong() * 2
            iterator.remove()
        }
    }

    private fun affected(key: String, paths: Set<String>): Boolean {
        if (key.isBlank()) return true // Old cache formats did not store the query key.
        if (key.startsWith("document:")) return key.removePrefix("document:") in paths
        val query = runCatching { JSONObject(key) }.getOrNull() ?: return true
        val collection = query.optString("collection")
        return paths.any { path ->
            val parent = path.substringBeforeLast('/')
            if (query.optBoolean("group")) parent.substringAfterLast('/') == collection else parent == collection
        }
    }

    private fun entry(userId: String, key: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("$userId\u0000$key".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$hash.json")
    }
}

internal class SnapshotCodec<T>(
    val key: String,
    val encode: (T) -> String,
    val decode: (String) -> Pair<String, T>
)
