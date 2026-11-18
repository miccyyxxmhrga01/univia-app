package com.example.kayara.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.example.kayara.BuildConfig
import com.example.kayara.auth.SupabaseAuth
import com.google.android.gms.tasks.Task
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Re-encoding strips location metadata; Storage RLS restricts writes to the authenticated UUID. */
fun SupabaseDatabase.uploadRegistrationAvatar(context: Context, uri: Uri): Task<String> = async {
    val auth = SupabaseAuth.getInstance()
    val identity = checkNotNull(auth.currentUser)
    check(identity.isEmailVerified)
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Choose a supported photo." }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
    val bitmap = resolver.openInputStream(uri).use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: error("Unable to read this photo.")
    val matrix = Matrix()
    val orientation = runCatching { resolver.openInputStream(uri).use { ExifInterface(checkNotNull(it)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } }.getOrDefault(1)
    when (orientation) {
        2 -> matrix.setScale(-1f, 1f)
        3 -> matrix.setRotate(180f)
        4 -> matrix.setScale(1f, -1f)
        5 -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
        6 -> matrix.setRotate(90f)
        7 -> { matrix.setRotate(270f); matrix.postScale(-1f, 1f) }
        8 -> matrix.setRotate(270f)
    }
    // The centred square is what the circular preview shows, so every avatar surface matches it.
    val side = minOf(bitmap.width, bitmap.height)
    val oriented = Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side, matrix, true)
    val bytes = ByteArrayOutputStream().use { stream -> oriented.compress(Bitmap.CompressFormat.JPEG, 85, stream); stream.toByteArray() }
    if (oriented !== bitmap) oriented.recycle()
    bitmap.recycle()
    check(bytes.size <= 2 * 1024 * 1024)
    val path = "${identity.authId}/${UUID.randomUUID()}.jpg"
    val connection = URL(BuildConfig.SUPABASE_URL + "/storage/v1/object/univia-avatars/" + path).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"; connection.connectTimeout = 15_000; connection.readTimeout = 30_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
        connection.setRequestProperty("Authorization", "Bearer ${auth.accessToken()}")
        connection.setRequestProperty("Content-Type", "image/jpeg")
        connection.doOutput = true; connection.setFixedLengthStreamingMode(bytes.size)
        connection.outputStream.use { it.write(bytes) }
        check(connection.responseCode in 200..299) { "Photo upload failed." }
        check(auth.currentUser?.authId == identity.authId)
        BuildConfig.SUPABASE_URL + "/storage/v1/object/public/univia-avatars/" + path
    } finally { connection.disconnect() }
}

/** Best effort: removes a registration photo the student replaced or removed. Storage RLS limits it to their own folder. */
fun SupabaseDatabase.deleteRegistrationAvatar(url: String): Task<Unit> = async {
    val prefix = BuildConfig.SUPABASE_URL + "/storage/v1/object/public/univia-avatars/"
    require(url.startsWith(prefix))
    val path = url.removePrefix(prefix)
    val auth = SupabaseAuth.getInstance()
    require(path.substringBefore('/') == checkNotNull(auth.currentUser).authId)
    val connection = URL(BuildConfig.SUPABASE_URL + "/storage/v1/object/univia-avatars/" + path).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "DELETE"; connection.connectTimeout = 15_000; connection.readTimeout = 15_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
        connection.setRequestProperty("Authorization", "Bearer ${auth.accessToken()}")
        check(connection.responseCode in 200..299)
    } finally { connection.disconnect() }
}
