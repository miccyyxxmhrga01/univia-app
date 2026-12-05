package com.example.kayara

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DatabaseException
import com.example.kayara.data.DocumentJson
import com.example.kayara.data.QuerySnapshot
import com.example.kayara.data.SnapshotCache
import com.example.kayara.data.SupabaseDatabase
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** One stored record (an uploaded file, a folder, a renewal requirement) with only what the browser shows. */
internal data class LibraryRecord(val id: String, val values: Map<String, Any?>) {
    fun text(key: String) = (values[key] as? String).orEmpty().trim()
    fun time(key: String) = DocumentLibrary.millis(values[key])
}

/** What the server returned for one organization; cached as is and turned into a [DocumentLibrary] on demand. */
internal data class LibrarySource(
    val organization: Map<String, Any?>, val application: Map<String, Any?>?,
    val folders: List<LibraryRecord>, val documents: List<LibraryRecord>, val renewals: List<LibraryRecord>
)

/** A folder row. [id] is the organizationFolders id; blank for a system folder (which can't be renamed or deleted). */
internal data class LibraryFolder(val key: String, val id: String, val name: String, val items: Int)

/** A file row. [entry] carries the record's signing and review state; application files have none. */
internal data class LibraryFile(
    val source: String, val id: String, val name: String, val detail: String, val date: Long,
    val size: String, val url: String, val entry: CoordinatorEntry?
) {
    companion object { const val APPLICATION = "application" }
}

/**
 * An organization's documents as one tree (Documents redesign, user request 2026-11-20).
 * - [ROOT] ("") holds the system folders, the folders a manager created at the top, and loose files.
 * - "sys:<name>" is a system or older named folder: Organization Requirements (the approved registration packet),
 *   Documents <year> (the renewal packet) and folders named on uploaded files.
 * - Any other key is a created folder's id (organizationFolders/{id}, parentId = the key it sits in).
 * Both Documents screens read the same tree, so a folder opens at once from what the list already loaded.
 */
internal class DocumentLibrary private constructor(
    val organizationName: String,
    private val folders: Map<String, List<LibraryFolder>>,
    private val files: Map<String, List<LibraryFile>>
) {
    fun folders(key: String) = folders[key].orEmpty()
    fun files(key: String) = files[key].orEmpty()

    companion object {
        const val ROOT = ""
        const val ORIGINAL = "Organization Requirements"

        /** Where a file or folder lives: a created folder's id, a system folder's "sys:" key, or the top level. */
        fun key(folderId: String, folderName: String) = when {
            folderId.isNotBlank() -> folderId
            folderName.isBlank() -> ROOT
            else -> "sys:$folderName"
        }

        fun millis(value: Any?): Long = when (value) {
            is Timestamp -> value.toDate().time
            is Number -> value.toLong()
            else -> 0L
        }

        private fun number(value: Any?) = when (value) {
            is Number -> value.toLong().toString()
            is String -> value.trim()
            else -> ""
        }

        fun from(s: LibrarySource): DocumentLibrary {
            val files = linkedMapOf<String, MutableList<LibraryFile>>()
            fun put(key: String, file: LibraryFile) { files.getOrPut(key) { mutableListOf() } += file }
            val renewal = (s.organization["documentsFolderName"] as? String).orEmpty().trim()

            // The approved registration packet: adminApplications.documents, or the older single documentUrl.
            val application = s.application?.takeIf { (it["status"] as? String) in setOf("approved", "active") }
            if (application != null) {
                val date = millis(application["createdAt"])
                val packet = (application["documents"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
                packet.forEach { m ->
                    put("sys:$ORIGINAL", LibraryFile(LibraryFile.APPLICATION, "", (m["label"] as? String)?.trim().orEmpty().ifBlank { "Document" },
                        (m["fileName"] as? String)?.trim().orEmpty(), date, "", (m["url"] as? String)?.trim().orEmpty(), null))
                }
                val old = (application["documentUrl"] as? String)?.trim().orEmpty()
                if (packet.isEmpty() && old.isNotBlank())
                    put("sys:$ORIGINAL", LibraryFile(LibraryFile.APPLICATION, "", "Submitted document", "", date, "", old, null))
            }

            // This year's renewal requirements, in requirement order, inside the "Documents <year>" folder.
            val year = renewal.removePrefix("Documents ").trim()
            if (renewal.isNotBlank() && year.isNotBlank()) s.renewals.filter { it.text("academicYear") == year }
                .sortedBy { number(it.values["requirementNumber"]).toIntOrNull() ?: Int.MAX_VALUE }
                .forEach { r ->
                    val n = number(r.values["requirementNumber"])
                    val name = r.text("requirementName").ifBlank { "Renewal requirement" }
                    put("sys:$renewal", LibraryFile("renewalRequirements", r.id, if (n.isBlank()) name else "$n. $name", r.text("fileName"),
                        r.time("uploadedAt").takeIf { it > 0 } ?: r.time("createdAt"), r.text("fileSize"), r.text("fileUrl"), CoordinatorEntry(r.id, r.values)))
                }

            // Uploads, newest first: folderId for created folders, folderName for system folders, neither at the top level.
            s.documents.sortedByDescending { it.time("createdAt") }.forEach { d ->
                put(key(d.text("folderId"), d.text("folderName")), LibraryFile("organizationDocuments", d.id, d.text("fileName").ifBlank { "Document" }, "",
                    d.time("createdAt"), d.text("fileSize"), d.text("fileUrl").ifBlank { d.text("documentUrl") }, CoordinatorEntry(d.id, d.values)))
            }

            // Folders: system folders at the top level (the renewal folder even while empty), then created folders.
            val children = linkedMapOf<String, MutableList<Pair<String, String>>>()
            fun child(parent: String, key: String, name: String) { children.getOrPut(parent) { mutableListOf() } += key to name }
            val system = linkedSetOf<String>()
            files.keys.filter { it.startsWith("sys:") }.forEach { system += it.removePrefix("sys:") }
            if (renewal.isNotBlank()) system += renewal
            system.forEach { child(ROOT, "sys:$it", it) }
            s.folders.forEach { f ->
                val name = f.text("name")
                if (name.isNotBlank()) child((f.values["parentId"] as? String).orEmpty().trim(), f.id, name)
            }
            val folders = children.mapValues { (_, list) ->
                list.map { (key, name) ->
                    LibraryFolder(key, if (key.startsWith("sys:")) "" else key, name, (children[key]?.size ?: 0) + (files[key]?.size ?: 0))
                }.sortedBy { it.name.lowercase() }
            }
            return DocumentLibrary((s.organization["orgName"] as? String).orEmpty().trim(), folders, files)
        }
    }
}

/**
 * Loads and caches each organization's [DocumentLibrary] per signed-in account. Screens draw the saved tree at once
 * (memory, then disk) and replace it when the server answers, so Documents never opens on a blank page twice.
 * The cache holds only display data (bulky values such as drawn signatures are dropped) and is cleared when the
 * account changes; every action still goes through the server's permission checks.
 */
internal object DocumentLibraryStore {
    private val io = Executors.newFixedThreadPool(2)
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val memory = ConcurrentHashMap<String, DocumentLibrary>()
    private val tickets = ConcurrentHashMap<String, Long>()
    @Volatile private var disk: SnapshotCache? = null

    private fun uid() = SupabaseAuth.getInstance().currentUser?.uid.orEmpty()
    private fun slot(uid: String, organizationId: String) = "$uid|$organizationId"

    private fun disk(c: Context): SnapshotCache = disk ?: synchronized(this) {
        disk ?: SnapshotCache(File(c.applicationContext.cacheDir, "documents-library-v1"), maxBytes = 16L * 1024 * 1024, maxEntries = 64).also { cache ->
            disk = cache
            var previous = uid()
            SupabaseAuth.getInstance().addAuthStateListener { auth ->
                val now = auth.currentUser?.uid.orEmpty()
                if (now != previous) { memory.clear(); cache.invalidate(); io.execute { cache.flushInvalidations() } }
                previous = now
            }
        }
    }

    /** The last tree this account loaded for [organizationId], from memory only: safe to call while building a screen. */
    fun peek(organizationId: String): DocumentLibrary? = memory[slot(uid(), organizationId)]

    /**
     * Delivers the saved tree (only when [peek] had none) through [cached], then the server's tree or the error through
     * [fresh]. Callbacks run on the main thread and only for the account that asked. A newer load for the same
     * organization supersedes an older one, so a slow first load never overwrites what an upload just refreshed.
     */
    fun load(c: Context, organizationId: String, cached: (DocumentLibrary) -> Unit, fresh: (DocumentLibrary?, Exception?) -> Unit) {
        val uid = uid()
        val cache = disk(c)
        val revision = cache.revision()
        val slot = slot(uid, organizationId)
        val ticket = tickets.merge(slot, 1L) { a, b -> a + b } ?: 1L
        fun deliver(work: () -> Unit) = main.post { if (uid() == uid && tickets[slot] == ticket) work() }
        io.execute {
            if (uid.isBlank()) { deliver { fresh(null, IllegalStateException("Please sign in again.")) }; return@execute }
            if (memory[slot] == null) runCatching { cache.read(uid, cacheKey(organizationId))?.let { DocumentLibrary.from(decode(it)) } }.getOrNull()?.let { saved ->
                memory.putIfAbsent(slot, saved)
                deliver { cached(saved) }
            }
            try {
                val source = fetch(organizationId)
                val library = DocumentLibrary.from(source)
                if (uid() != uid || tickets[slot] != ticket) return@execute
                memory[slot] = library
                deliver { fresh(library, null) }
                cache.write(uid, cacheKey(organizationId), encode(source), revision)
            } catch (error: Exception) {
                deliver { fresh(null, error) }
            }
        }
    }

    private fun cacheKey(organizationId: String) = "documents:$organizationId"

    private fun <T> await(task: Task<T>): T = try {
        Tasks.await(task, 45, TimeUnit.SECONDS)
    } catch (error: ExecutionException) {
        throw (error.cause as? Exception) ?: error
    }

    private fun denied(error: Exception) = error is DatabaseException && error.code == DatabaseException.Code.PERMISSION_DENIED

    /**
     * Reads everything the browser shows. A list the account may not read counts as empty (students don't see every
     * collection); any other failure fails the load, so a half-loaded tree is never shown as current or cached.
     */
    private fun fetch(organizationId: String): LibrarySource {
        val db = SupabaseDatabase.getInstance()
        val record = db.collection("organizations").document(organizationId).get()
        val folders = db.collection("organizationFolders").whereEqualTo("organizationId", organizationId).get()
        val documents = db.collection("organizationDocuments").whereEqualTo("organizationId", organizationId).get()
        val renewals = db.collection("renewalRequirements").whereEqualTo("organizationId", organizationId).get()
        val organization = await(record)
        if (!organization.exists()) throw IllegalStateException("This organization's record was not found.")
        fun rows(task: Task<QuerySnapshot>): List<LibraryRecord> = try {
            await(task).documents.map { LibraryRecord(it.id, slim(it.data.orEmpty())) }
        } catch (error: Exception) {
            if (denied(error)) emptyList() else throw error
        }
        val applicationId = organization.getString("applicationId").orEmpty().trim()
        val application = if (applicationId.isBlank()) null else try {
            await(db.collection("adminApplications").document(applicationId).get()).data?.let(::slim)
        } catch (error: Exception) {
            if (denied(error)) null else throw error
        }
        return LibrarySource(slim(organization.data.orEmpty()), application, rows(folders), rows(documents), rows(renewals))
    }

    /** Drawn signatures and other long values aren't shown in the browser; leaving them out keeps the cache small. */
    private fun slim(values: Map<String, Any?>): Map<String, Any?> = values.mapValues { (_, value) -> slimValue(value) }
    private fun slimValue(value: Any?): Any? = when (value) {
        is String -> if (value.length > 4096) null else value
        is Map<*, *> -> value.entries.associate { (k, v) -> k.toString() to slimValue(v) }
        is List<*> -> value.map(::slimValue)
        else -> value
    }

    private fun encode(s: LibrarySource): String = JSONObject()
        .put("organization", DocumentJson.encode(s.organization))
        .put("application", DocumentJson.encode(s.application))
        .put("folders", rows(s.folders)).put("documents", rows(s.documents)).put("renewals", rows(s.renewals)).toString()

    private fun rows(list: List<LibraryRecord>) = JSONArray().apply {
        list.forEach { put(JSONObject().put("id", it.id).put("data", DocumentJson.encode(it.values))) }
    }

    @Suppress("UNCHECKED_CAST")
    private fun decode(payload: String): LibrarySource {
        val json = JSONObject(payload)
        fun map(value: Any?) = DocumentJson.decode(value) as? Map<String, Any?>
        fun rows(name: String) = json.getJSONArray(name).let { array ->
            (0 until array.length()).map { array.getJSONObject(it) }.map { LibraryRecord(it.getString("id"), map(it.get("data")).orEmpty()) }
        }
        return LibrarySource(map(json.get("organization")).orEmpty(), map(json.opt("application")), rows("folders"), rows("documents"), rows("renewals"))
    }
}
