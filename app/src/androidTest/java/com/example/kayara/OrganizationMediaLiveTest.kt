package com.example.kayara

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.uploadRegistrationAvatar
import com.google.android.gms.tasks.Tasks
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Opt-in live Storage check. Uses the signed-in account without changing any profile or organization. */
@RunWith(AndroidJUnit4::class)
class OrganizationMediaLiveTest {
    @Test fun uploadResizesRotatesStripsMetadataAndRemovesItsTemporaryObject() {
        assumeTrue("Requires explicit live-media opt-in", InstrumentationRegistry.getArguments().getString("organizationMediaLive") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val auth = SupabaseAuth.getInstance()
        val user = checkNotNull(auth.currentUser) { "Sign in on the connected phone first." }
        assertTrue("A verified account is required", user.isEmailVerified)
        val db = SupabaseDatabase.getInstance()
        val access = Tasks.await(db.accountAccess(), 45, TimeUnit.SECONDS)
        assertTrue("Requires organization editing access", access.coordinator || access.organizations.isNotEmpty())
        val input = File.createTempFile("univia-media-test-", ".jpg", context.cacheDir)
        val receipt = File(context.filesDir, "organization-media-live-receipt.json")
        val result = JSONObject().put("uploaded", false).put("cleaned", false)
        var objectPath: String? = null
        try {
            val source = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888)
            try {
                source.eraseColor(0xFF3654E8.toInt())
                input.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            } finally { source.recycle() }
            ExifInterface(input.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                setAttribute(ExifInterface.TAG_ARTIST, "Temporary UNIVIA media test")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "10/1,0/1,0/1")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                saveAttributes()
            }
            val url = Tasks.await(db.uploadRegistrationAvatar(context, Uri.fromFile(input)), 90, TimeUnit.SECONDS)
            val prefix = BuildConfig.SUPABASE_URL + "/storage/v1/object/public/univia-avatars/"
            assertTrue("Upload must return the configured public-media bucket", url.startsWith(prefix))
            val path = url.removePrefix(prefix)
            require(path.matches(Regex(Regex.escape(user.authId) + "/[a-f0-9-]{36}\\.jpg")))
            objectPath = path
            result.put("uploaded", true).put("objectPath", path)
            receipt.writeText(result.toString())
            val connection = URL(url).openConnection() as HttpURLConnection
            val bytes = try {
                connection.connectTimeout = 15_000; connection.readTimeout = 30_000
                assertEquals("The public organization photo is readable", 200, connection.responseCode)
                assertTrue(connection.contentType.orEmpty().startsWith("image/jpeg"))
                connection.inputStream.use { it.readBytes() }
            } finally { connection.disconnect() }
            assertTrue("Upload respects the bucket size limit", bytes.size <= 2 * 1024 * 1024)
            val output = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            try {
                assertTrue("Photo is resized before upload", maxOf(output.width, output.height) <= 1024)
                assertTrue("EXIF rotation is applied to pixels", output.height > output.width)
                result.put("width", output.width).put("height", output.height).put("bytes", bytes.size)
            } finally { output.recycle() }
            bytes.inputStream().use { stream ->
                val metadata = ExifInterface(stream)
                assertNull("Location metadata must be stripped", metadata.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
                assertNull("Source metadata must be stripped", metadata.getAttribute(ExifInterface.TAG_ARTIST))
            }
            assertEquals("The existing session is preserved", user.uid, auth.currentUser?.uid)
            result.put("checksPassed", true)
        } finally {
            input.delete()
            try {
                objectPath?.let { path ->
                    check(auth.currentUser?.authId == user.authId) { "Session changed; temporary image needs cleanup." }
                    val connection = URL(BuildConfig.SUPABASE_URL + "/storage/v1/object/univia-avatars").openConnection() as HttpURLConnection
                    try {
                        connection.requestMethod = "DELETE"
                        connection.connectTimeout = 15_000; connection.readTimeout = 30_000
                        connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                        connection.setRequestProperty("Authorization", "Bearer ${auth.accessToken()}")
                        connection.setRequestProperty("Content-Type", "application/json")
                        val body = JSONObject().put("prefixes", JSONArray().put(path)).toString().toByteArray()
                        connection.doOutput = true; connection.setFixedLengthStreamingMode(body.size)
                        connection.outputStream.use { it.write(body) }
                        assertTrue("Temporary object cleanup must succeed", connection.responseCode in 200..299)
                        val removed = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
                        assertTrue("Cleanup removes only this test's object", removed.length() == 1 && removed.getJSONObject(0).getString("name") == path)
                        result.put("cleaned", true)
                    } finally { connection.disconnect() }
                }
            } finally { receipt.writeText(result.toString()) }
        }
    }
}
