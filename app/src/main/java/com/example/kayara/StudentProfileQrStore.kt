package com.example.kayara

import android.content.Context
import android.graphics.Bitmap
import android.util.AtomicFile
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.io.File
import java.security.MessageDigest

/** Uploaded QR images stay private to this app and are separated by signed-in account. */
class StudentProfileQrStore(context: Context, uid: String,
    directory: File = File(context.filesDir, "profile-qrs"), preferencesName: String = "univia.profile.qr") {
    private val key = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    private val file = File(directory, "$key.png")
    private val preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    fun uploaded(): File? = file.takeIf { it.isFile && preferences.getBoolean(key, false) }
    fun useGenerated() { preferences.edit().putBoolean(key, false).apply() }

    fun import(bitmap: Bitmap): File {
        decode(bitmap) // A normal photograph must not replace a working QR image.
        file.parentFile!!.mkdirs()
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            atomic.finishWrite(output)
        } catch (error: Exception) {
            atomic.failWrite(output); throw error
        }
        preferences.edit().putBoolean(key, true).apply()
        return file
    }

    companion object {
        fun decode(bitmap: Bitmap): String {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
            return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)).text
        }
    }
}
