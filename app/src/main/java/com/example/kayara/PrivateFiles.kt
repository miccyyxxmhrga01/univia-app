package com.example.kayara

import android.app.Activity
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.widget.Toast
import com.example.kayara.data.SupabaseDatabase
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Private document storage. Records keep storage://univia-documents/... references; bbco-data issues
 * short-lived signed upload and download links only after the server authorizes the account.
 * Older Cloudinary https links still open directly.
 */
internal object PrivateFiles {
    const val PREFIX = "storage://univia-documents/"
    private const val MAX_BYTES = 25L * 1024 * 1024
    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val storageBase get() = BuildConfig.SUPABASE_URL + "/storage/v1/object/"

    fun isPrivate(url: String) = url.startsWith(PREFIX)

    /** Uploads a membership application file and returns its private reference. Callbacks run on the main thread. */
    fun uploadMembershipFile(context: Context, uri: Uri, organizationId: String, fileName: String,
                             onSuccess: (String) -> Unit, onError: (String) -> Unit) {
        upload(context, uri, JSONObject().put("command", "upload").put("purpose", "membership")
            .put("organizationId", organizationId).put("fileName", fileName), onSuccess, onError)
    }

    fun uploadCampusTemplate(context: Context, uri: Uri, fileName: String,
                             onSuccess: (String) -> Unit, onError: (String) -> Unit) {
        upload(context, uri, JSONObject().put("command", "upload").put("purpose", "campus_template")
            .put("fileName", fileName), onSuccess, onError)
    }

    /** Uploads a photo for a conversation the account can read (migration 20261117110000). */
    fun uploadChatPhoto(context: Context, uri: Uri, room: String,
                        onSuccess: (String) -> Unit, onError: (String) -> Unit) {
        upload(context, uri, JSONObject().put("command", "upload").put("purpose", "chat_photo")
            .put("room", room).put("extension", "jpg"), onSuccess, onError)
    }

    /** A five-minute signed link for showing a private reference in the app, or null when it's not allowed. */
    fun signedLink(ref: String, done: (String?) -> Unit) {
        SupabaseDatabase.getInstance().storage(JSONObject().put("command", "download").put("ref", ref))
            .addOnSuccessListener { reply -> done(reply.optString("url").takeIf { it.startsWith(storageBase + "sign/") }) }
            .addOnFailureListener { done(null) }
    }

    private fun upload(context: Context, uri: Uri, request: JSONObject,
                       onSuccess: (String) -> Unit, onError: (String) -> Unit) {
        val resolver = context.applicationContext.contentResolver
        SupabaseDatabase.getInstance().storage(request)
            .addOnSuccessListener { reply ->
                val target = reply.optString("uploadUrl")
                val ref = reply.optString("ref")
                if (!target.startsWith(storageBase + "upload/sign/") || !isPrivate(ref)) {
                    onError("The upload link was invalid. Try again."); return@addOnSuccessListener
                }
                io.execute {
                    val result = runCatching { put(resolver, uri, target, reply.optString("contentType")) }
                    main.post { result.fold({ onSuccess(ref) }, { onError(it.message ?: "Upload failed.") }) }
                }
            }
            .addOnFailureListener { onError(it.message ?: "Upload failed.") }
    }

    private fun put(resolver: ContentResolver, uri: Uri, target: String, contentType: String) {
        val size = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
            } ?: -1L
        }.getOrDefault(-1L)
        if (size > MAX_BYTES) throw IOException("Choose a file smaller than 25 MB.")
        val connection = URL(target).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "PUT"
            connection.doOutput = true
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Content-Type", contentType.ifBlank { "application/octet-stream" })
            connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            connection.setRequestProperty("x-upsert", "false")
            if (size > 0) connection.setFixedLengthStreamingMode(size) else connection.setChunkedStreamingMode(64 * 1024)
            val input = resolver.openInputStream(uri) ?: throw IOException("The file couldn't be read.")
            input.use { source ->
                connection.outputStream.use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_BYTES) throw IOException("Choose a file smaller than 25 MB.")
                        output.write(buffer, 0, count)
                    }
                }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw IOException(if (status == 413) "Choose a file smaller than 25 MB." else "Upload failed ($status). Try again.")
        } finally {
            connection.disconnect()
        }
    }

    /** Opens a private reference through a five-minute signed link, or an older https link directly. */
    fun open(context: Context, url: String) {
        if (!isPrivate(url)) {
            if (url.startsWith("https://")) view(context, url) else notice(context, "This file link is unavailable.")
            return
        }
        SupabaseDatabase.getInstance().storage(JSONObject().put("command", "download").put("ref", url))
            .addOnSuccessListener { reply ->
                val link = reply.optString("url")
                if (link.startsWith(storageBase + "sign/")) view(context, link) else notice(context, "This document couldn't be opened.")
            }
            .addOnFailureListener { notice(context, it.message ?: "This document couldn't be opened.") }
    }

    private fun view(context: Context, link: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure { notice(context, "No app found to open this file.") }
    }

    private fun notice(context: Context, message: String) = Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
}
