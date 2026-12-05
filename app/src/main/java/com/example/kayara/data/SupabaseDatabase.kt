package com.example.kayara.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.kayara.BuildConfig
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.example.kayara.auth.SupabaseAuth
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.File
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Supabase Postgres access through the Supabase-authenticated bbco-data Edge Function. */
class SupabaseDatabase private constructor() {
    private val io = Executors.newFixedThreadPool(6)
    // Cache hits must never queue behind slow HTTP requests.
    private val cacheIo = Executors.newSingleThreadExecutor()
    private val scheduler = Executors.newScheduledThreadPool(1)
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val activeListeners = Collections.newSetFromMap(ConcurrentHashMap<Runnable, Boolean>())
    @Volatile private var foreground = true
    @Volatile private var snapshotCache: SnapshotCache? = null

    fun initializeCache(context: Context) {
        if (snapshotCache != null) return
        snapshotCache = SnapshotCache(File(context.applicationContext.cacheDir, "dashboard-snapshots-v1"))
        val auth = SupabaseAuth.getInstance()
        var previousUser = auth.currentUser?.uid
        auth.addAuthStateListener {
            val user = it.currentUser?.uid
            if (user != previousUser) {
                snapshotCache?.invalidate()
                cacheIo.execute { snapshotCache?.flushInvalidations() }
            }
            previousUser = user
        }
    }

    fun setForeground(value: Boolean) {
        val wasForeground = foreground
        foreground = value
        if (value && !wasForeground) {
            activeListeners.forEach { it.run() }
        }
    }

    companion object {
        const val DEFAULT_POLL_SECONDS = 20L
        const val SLOW_POLL_SECONDS = 30L
        const val FAST_POLL_SECONDS = 4L
        private val shared by lazy { SupabaseDatabase() }
        fun getInstance() = shared
    }

    fun collection(path: String) = CollectionReference(this, validPath(path, document = false))
    fun collectionGroup(name: String): Query {
        require(name.isNotBlank() && '/' !in name)
        return Query(this, name, group = true)
    }
    fun batch() = WriteBatch(this)

    fun accountAccess(): Task<AccountAccess> = async {
        AccountAccess.fromJson(request("access", JSONObject()))
    }

    fun registrationConfig(): Task<JSONObject> = async { request("registration_config", JSONObject()) }
    fun organizationWorkflow(body:JSONObject):Task<JSONObject> = async {
        val result=request("org_workflow",body)
        if(body.optString("command")!="document_info")snapshotCache?.invalidate()
        result
    }
    /** Forms & Requirements commands; scope and authority are enforced by bbco_process. */
    fun forms(body: JSONObject): Task<JSONObject> = async { request("process", body) }
    /** Signed private-document links; bbco_storage authorizes every upload and download. */
    fun storage(body: JSONObject): Task<JSONObject> = async { request("storage", body) }
    /** Coordinator President assignment; bbco_organization_access audits and notifies. */
    fun organizationAccess(body: JSONObject): Task<JSONObject> = async {
        val result = request("organization_access", body)
        if (body.optString("command") != "history") snapshotCache?.invalidate()
        result
    }
    fun completeRegistration(preferences: JSONObject): Task<AccountAccess> = async {
        AccountAccess.fromJson(request("complete_registration", preferences))
    }

    fun emailCodeStatus(): Task<EmailCodeReply> = async {
        EmailCodeReply.fromJson(request("otp_status", JSONObject()), status = true)
    }
    fun sendEmailCode(): Task<EmailCodeReply> = async {
        EmailCodeReply.fromJson(request("otp_send", JSONObject()), status = false)
    }
    fun verifyEmailCode(code: String): Task<EmailCodeReply> = async {
        EmailCodeReply.fromJson(request("otp_verify", JSONObject().put("code", code)), status = false)
    }
    fun emailSenderStatus(): Task<EmailSenderStatus> = async {
        EmailSenderStatus.fromJson(request("otp_sender", JSONObject()))
    }
    fun configureEmailSender(email: String, password: String): Task<EmailSenderStatus> = async {
        EmailSenderStatus.fromJson(request("otp_configure", JSONObject().put("email", email).put("password", password)))
    }

    fun watchAccountAccess(callback: (AccountAccess?, Exception?) -> Unit): ListenerRegistration = listen({
        val result = request("access", JSONObject())
        result.toString() to AccountAccess.fromJson(result)
    }, callback)

    internal fun <T> async(work: () -> T): Task<T> = Tasks.call(io, work)

    /** Explicit display reads; validation and transaction reads remain server-only by default. */
    internal fun <T> read(codec: SnapshotCodec<T>, useCache: Boolean, load: () -> T): Task<T> {
        val completion = TaskCompletionSource<T>()
        val uid = SupabaseAuth.getInstance().currentUser?.uid
        val cache = snapshotCache
        val revision = cache?.revision()
        val current = { SupabaseAuth.getInstance().currentUser?.uid == uid }
        cacheIo.execute {
            val saved = if (useCache && uid != null && current()) cache?.read(uid, codec.key) else null
            val cached = saved?.let { runCatching { codec.decode(it).second }.getOrNull() }
            if (cached != null && current() && cache?.revision() == revision) completion.trySetResult(cached)
            io.execute {
                try {
                    if (!current()) throw DatabaseException("Your sign-in session changed. Please try again.", DatabaseException.Code.PERMISSION_DENIED)
                    val value = load()
                    if (!current()) throw DatabaseException("Your sign-in session changed. Please try again.", DatabaseException.Code.PERMISSION_DENIED)
                    completion.trySetResult(value)
                    save(codec, value, uid, revision)
                } catch (error: Exception) {
                    if (error is DatabaseException && error.code == DatabaseException.Code.PERMISSION_DENIED && current())
                        snapshotCache?.invalidate()
                    completion.trySetException(error)
                }
            }
        }
        return completion.task
    }

    private fun <T> save(codec: SnapshotCodec<T>, value: T, uid: String?, revision: Long?) {
        if (uid == null || revision == null) return
        cacheIo.execute {
            if (SupabaseAuth.getInstance().currentUser?.uid != uid) return@execute
            val cache = snapshotCache ?: return@execute
            if (cache.revision() != revision) return@execute
            runCatching {
                cache.write(uid, codec.key, codec.encode(value), revision)
                // A collection response also primes organization/profile detail pages.
                val documents = when (value) {
                    is QuerySnapshot -> value.documents
                    else -> emptyList()
                }
                documents.take(32).forEach { document ->
                    cache.write(uid, "document:${document.reference.path}", encodeSnapshots(listOf(document)), revision)
                }
            }
        }
    }

    internal fun request(action: String, request: JSONObject): JSONObject {
        val user = SupabaseAuth.getInstance().currentUser
        try {
            val token = user?.let { SupabaseAuth.getInstance().accessToken() }
            val connection = URL(BuildConfig.SUPABASE_URL + "/functions/v1/bbco-data")
                .openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.instanceFollowRedirects = false
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                val bytes = JSONObject().put("action", action).put("request", request)
                    .toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
                val status = connection.responseCode
                if (connection.getHeaderField("X-Univia-Auth-Provider") != "supabase") {
                    throw DatabaseException("The account service needs an update. Please contact your coordinator.", DatabaseException.Code.UNAVAILABLE)
                }
                val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                val result = if (body.isBlank()) JSONObject() else JSONObject(body)
                if (status !in 200..299) {
                    val code = when {
                        result.optString("code") == "40001" -> DatabaseException.Code.CONFLICT
                        status == 401 || status == 403 -> DatabaseException.Code.PERMISSION_DENIED
                        status == 400 || status == 409 -> DatabaseException.Code.INVALID_ARGUMENT
                        status >= 500 -> DatabaseException.Code.UNAVAILABLE
                        else -> DatabaseException.Code.UNKNOWN
                    }
                    throw DatabaseException(result.optString("error", "Database request failed ($status)."), code,
                        serverCode = result.optString("code").takeIf { it.isNotBlank() },
                        retryAfterSeconds = result.optInt("retry_after", 0).coerceIn(0, 86_400))
                }
                if (SupabaseAuth.getInstance().currentUser?.uid != user?.uid) {
                    throw DatabaseException("Your sign-in session changed. Please try again.", DatabaseException.Code.PERMISSION_DENIED)
                }
                return result
            } finally { connection.disconnect() }
        } catch (error: SocketTimeoutException) {
            throw DatabaseException("The database request timed out.", DatabaseException.Code.DEADLINE_EXCEEDED, error)
        } catch (error: IOException) {
            throw DatabaseException("Unable to reach the database. Check your connection.", DatabaseException.Code.UNAVAILABLE, error)
        } catch (error: com.example.kayara.auth.SupabaseAuthException) {
            if (error.errorCode in setOf("network_error", "unavailable") || error.status >= 500)
                throw DatabaseException("Unable to refresh your connection. Showing saved content.", DatabaseException.Code.UNAVAILABLE, error)
            throw error
        }
    }

    @Suppress("UNCHECKED_CAST")
    internal fun documents(response: JSONObject): List<DocumentSnapshot> {
        val rows = response.getJSONArray("documents")
        return (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            DocumentSnapshot(
                DocumentReference(this, row.getString("path")),
                DocumentJson.decode(row.getJSONObject("data")) as Map<String, Any?>,
                row.getLong("version")
            )
        }
    }

    internal fun get(reference: DocumentReference): DocumentSnapshot =
        documents(request("read", JSONObject().put("path", reference.path))).firstOrNull()
            ?: DocumentSnapshot(reference, null)

    internal fun commit(writes: List<JSONObject>, reads: Map<String, Long> = emptyMap()) {
        require(writes.size <= 500) { "A batch supports at most 500 writes." }
        request("commit", JSONObject().put("request_id", UUID.randomUUID().toString())
            .put("writes", JSONArray(writes))
            .put("reads", JSONArray(reads.map { (path, version) ->
                JSONObject().put("path", path).put("version", version)
            })))
        snapshotCache?.let { cache ->
            cache.invalidatePaths(writes.map { it.getString("path") }.toSet())
            cache.flushInvalidations()
        }
    }

    fun <T> runTransaction(work: (Transaction) -> T): Task<T> = async {
        for (attempt in 0 until 5) {
            val transaction = Transaction(this)
            val result = work(transaction)
            try {
                commit(transaction.writes, transaction.reads)
                return@async result
            } catch (error: DatabaseException) {
                if (error.code != DatabaseException.Code.CONFLICT || attempt == 4) throw error
            }
        }
        error("Transaction retry limit exceeded.")
    }

    /** Foreground listeners refresh on their configured cadence (default 20s) and emit only changed snapshots. */
    internal fun <T> listen(
        load: () -> Pair<String, T>,
        callback: (T?, Exception?) -> Unit,
        codec: SnapshotCodec<T>? = null,
        pollSeconds: Long = DEFAULT_POLL_SECONDS
    ): ListenerRegistration {
        val active = AtomicBoolean(true)
        val busy = AtomicBoolean(false)
        var fingerprint: String? = null
        var fingerprintRevision: Long? = null
        var failureMessage: String? = null
        var savedFingerprint: String? = null
        var savedRevision: Long? = null
        val uid = SupabaseAuth.getInstance().currentUser?.uid
        val ready = AtomicBoolean(false)
        val refresh = Runnable {
            if (!ready.get() || !foreground || !active.get() || !busy.compareAndSet(false, true)) return@Runnable
            io.execute {
                try {
                    if (SupabaseAuth.getInstance().currentUser?.uid != uid) return@execute
                    val cache = snapshotCache
                    val revision = cache?.revision()
                    val (nextFingerprint, value) = load()
                    if (cache?.revision() != revision) return@execute
                    if (nextFingerprint != fingerprint || revision != fingerprintRevision || failureMessage != null) {
                        fingerprint = nextFingerprint
                        fingerprintRevision = revision
                        failureMessage = null
                        main.post {
                            if (active.get() && SupabaseAuth.getInstance().currentUser?.uid == uid &&
                                cache?.revision() == revision) callback(value, null)
                        }
                    }
                    // Deliver the server result before optional disk work. Cache failures are harmless.
                    if (codec != null && cache != null && uid != null && revision != null &&
                        active.get() && SupabaseAuth.getInstance().currentUser?.uid == uid &&
                        (savedFingerprint != nextFingerprint || savedRevision != revision)) {
                        save(codec, value, uid, revision)
                        savedFingerprint = nextFingerprint
                        savedRevision = revision
                    }
                } catch (error: Exception) {
                    if (error is DatabaseException && error.code == DatabaseException.Code.PERMISSION_DENIED) {
                        snapshotCache?.invalidate()
                    }
                    // A lost connection must not replace useful cached content with an error screen.
                    val offline = error is IOException || error is DatabaseException &&
                        error.code in setOf(DatabaseException.Code.UNAVAILABLE, DatabaseException.Code.DEADLINE_EXCEEDED)
                    if (fingerprint != null && fingerprintRevision == snapshotCache?.revision() && offline) return@execute
                    if (error.message != failureMessage) {
                        fingerprint = null
                        failureMessage = error.message
                        main.post {
                            if (active.get() && SupabaseAuth.getInstance().currentUser?.uid == uid) callback(null, error)
                        }
                    }
                } finally { busy.set(false) }
            }
        }
        val interval = pollSeconds.coerceAtLeast(3L)
        activeListeners.add(refresh)
        val scheduled = scheduler.scheduleWithFixedDelay(refresh, interval, interval, TimeUnit.SECONDS)
        // Cache delivery always precedes the first HTTP request; cold reads start immediately afterward.
        cacheIo.execute {
            try {
                val cache = snapshotCache
                val revision = cache?.revision()
                if (codec != null && cache != null && uid != null && active.get()) {
                    val cached = cache.read(uid, codec.key)?.let { runCatching { codec.decode(it) }.getOrNull() }
                    if (cached != null && cache.revision() == revision) {
                        fingerprint = cached.first
                        fingerprintRevision = revision
                        main.post {
                            if (active.get() && SupabaseAuth.getInstance().currentUser?.uid == uid &&
                                cache.revision() == revision) callback(cached.second, null)
                        }
                    }
                }
            } finally { ready.set(true); refresh.run() }
        }
        return ListenerRegistration { active.set(false); activeListeners.remove(refresh); scheduled.cancel(false) }
    }
}

internal fun validPath(path: String, document: Boolean): String {
    val segments = path.split('/')
    require(segments.none { it.isBlank() } && (segments.size % 2 == 0) == document) { "Invalid database path." }
    return path
}

open class Query internal constructor(
    internal val db: SupabaseDatabase,
    internal val path: String,
    private val group: Boolean = false,
    private val filters: Map<String, Any?> = emptyMap(),
    private val orderField: String? = null,
    private val descending: Boolean = false,
    private val count: Long? = null,
    private val last: Boolean = false
) {
    enum class Direction { ASCENDING, DESCENDING }
    fun whereEqualTo(field: String, value: Any?) =
        Query(db, path, group, filters + (field to value), orderField, descending, count, last)
    fun orderBy(field: String, direction: Direction = Direction.ASCENDING) =
        Query(db, path, group, filters, field, direction == Direction.DESCENDING, count, last)
    fun limit(value: Long): Query {
        require(value > 0)
        return Query(db, path, group, filters, orderField, descending, value)
    }
    fun limitToLast(value: Long): Query {
        require(value > 0 && orderField != null) { "A last-page query requires a positive limit and an order field." }
        return Query(db, path, group, filters, orderField, descending, value, last = true)
    }
    private fun load(): QuerySnapshot {
        val rows = mutableListOf<DocumentSnapshot>()
        do {
            val pageSize = minOf(500L, (count ?: Long.MAX_VALUE) - rows.size).toInt()
            if (pageSize <= 0) break
            val response = db.request("read", JSONObject()
                .put("collection", path).put("group", group)
                .put("filters", DocumentJson.encode(filters))
                .put("order_by", orderField ?: JSONObject.NULL).put("descending", descending.xor(last))
                .put("limit", pageSize).put("offset", rows.size))
            val page = db.documents(response)
            rows.addAll(page)
            if (page.size < pageSize) break
        } while (rows.size.toLong() < (count ?: Long.MAX_VALUE))
        return QuerySnapshot(if (last) rows.asReversed() else rows)
    }
    fun get(useCache: Boolean = false): Task<QuerySnapshot> = db.read(codec(), useCache) { load() }
    fun addSnapshotListener(
        useCache: Boolean = true,
        pollSeconds: Long = SupabaseDatabase.DEFAULT_POLL_SECONDS,
        callback: (QuerySnapshot?, Exception?) -> Unit
    ): ListenerRegistration = db.listen(
        load = { val snapshot = load(); snapshot.documents.joinToString { "${it.reference.path}:${it.version}" } to snapshot },
        callback = callback,
        codec = if (useCache) codec() else null,
        pollSeconds = pollSeconds
    )

    private fun codec() = SnapshotCodec(
            key = JSONObject().put("collection", path).put("group", group)
                .put("filters", DocumentJson.encode(filters.toSortedMap()))
                .put("order_by", orderField ?: JSONObject.NULL).put("descending", descending)
                .put("limit", count ?: JSONObject.NULL).put("last", last).toString(),
            encode = { snapshot: QuerySnapshot -> encodeSnapshots(snapshot.documents) },
            decode = { payload ->
                val snapshot = QuerySnapshot(db.documents(JSONObject(payload)))
                snapshot.documents.joinToString { "${it.reference.path}:${it.version}" } to snapshot
            }
        )
}

class CollectionReference internal constructor(db: SupabaseDatabase, path: String) : Query(db, path) {
    val id: String get() = path.substringAfterLast('/')
    val parent: DocumentReference? get() = if ('/' in path) DocumentReference(db, path.substringBeforeLast('/')) else null
    fun document(id: String = UUID.randomUUID().toString()): DocumentReference {
        require(id.isNotBlank() && '/' !in id)
        return DocumentReference(db, "$path/$id")
    }
    fun add(data: Map<String, Any?>): Task<DocumentReference> = db.async {
        val ref = document()
        db.commit(listOf(write("set", ref, data)))
        ref
    }
}

class DocumentReference internal constructor(internal val db: SupabaseDatabase, val path: String) {
    init { validPath(path, document = true) }
    val id: String get() = path.substringAfterLast('/')
    val parent: CollectionReference get() = CollectionReference(db, path.substringBeforeLast('/'))
    fun collection(name: String) = db.collection("$path/$name")
    fun get(useCache: Boolean = false): Task<DocumentSnapshot> = db.read(codec(), useCache) { db.get(this) }
    /** Register a fresh profile without ever replacing an existing account record. */
    fun create(data: Map<String, Any?>): Task<Unit> = db.async {
        try {
            db.commit(listOf(write("set", this, data)), mapOf(path to 0L))
        } catch (error: DatabaseException) {
            if (error.code == DatabaseException.Code.CONFLICT) {
                throw DatabaseException("An account profile already exists. Please sign in.", DatabaseException.Code.INVALID_ARGUMENT)
            }
            throw error
        }
    }
    fun set(data: Map<String, Any?>, options: SetOptions? = null): Task<Unit> = db.async {
        db.commit(listOf(write("set", this, data, options != null)))
    }
    fun update(data: Map<String, Any?>): Task<Unit> = db.async { db.commit(listOf(write("update", this, data))) }
    fun update(field: String, value: Any?, vararg rest: Any?): Task<Unit> = update(fieldMap(field, value, rest))
    fun delete(): Task<Unit> = db.async { db.commit(listOf(write("delete", this))) }
    fun addSnapshotListener(
        useCache: Boolean = true,
        pollSeconds: Long = SupabaseDatabase.DEFAULT_POLL_SECONDS,
        callback: (DocumentSnapshot?, Exception?) -> Unit
    ): ListenerRegistration = db.listen(
        load = { val snapshot = db.get(this); snapshot.version.toString() to snapshot }, callback = callback,
        codec = if (useCache) codec() else null,
        pollSeconds = pollSeconds
    )

    private fun codec() = SnapshotCodec(
            key = "document:$path",
            encode = { snapshot: DocumentSnapshot -> encodeSnapshots(if (snapshot.exists()) listOf(snapshot) else emptyList()) },
            decode = { payload ->
                val snapshot = db.documents(JSONObject(payload)).firstOrNull() ?: DocumentSnapshot(this, null)
                snapshot.version.toString() to snapshot
            }
        )
}

open class WriteBatch internal constructor(internal val db: SupabaseDatabase) {
    internal val writes = mutableListOf<JSONObject>()
    fun set(ref: DocumentReference, data: Map<String, Any?>, options: SetOptions? = null): WriteBatch = apply {
        writes.add(write("set", ref, data, options != null))
    }
    fun update(ref: DocumentReference, data: Map<String, Any?>): WriteBatch = apply { writes.add(write("update", ref, data)) }
    fun update(ref: DocumentReference, field: String, value: Any?, vararg rest: Any?) = update(ref, fieldMap(field, value, rest))
    fun delete(ref: DocumentReference): WriteBatch = apply { writes.add(write("delete", ref)) }
    fun commit(): Task<Unit> = db.async { db.commit(writes.toList()) }
}

class Transaction internal constructor(db: SupabaseDatabase) : WriteBatch(db) {
    internal val reads = mutableMapOf<String, Long>()
    fun get(ref: DocumentReference): DocumentSnapshot {
        check(writes.isEmpty()) { "Read documents before writing in a transaction." }
        return db.get(ref).also { reads[ref.path] = it.version }
    }
}

private fun write(op: String, ref: DocumentReference, data: Map<String, Any?> = emptyMap(), merge: Boolean = false) =
    JSONObject().put("op", op).put("path", ref.path).put("data", DocumentJson.encode(data)).put("merge", merge)

private fun encodeSnapshots(documents: List<DocumentSnapshot>): String = JSONObject()
    .put("documents", JSONArray(documents.map { snapshot ->
        JSONObject().put("path", snapshot.reference.path).put("version", snapshot.version)
            .put("data", DocumentJson.encode(snapshot.data))
    })).toString()

private fun fieldMap(field: String, value: Any?, rest: Array<out Any?>): Map<String, Any?> {
    require(rest.size % 2 == 0)
    return linkedMapOf(field to value).apply {
        rest.toList().chunked(2).forEach { (key, item) -> put(key as String, item) }
    }
}
