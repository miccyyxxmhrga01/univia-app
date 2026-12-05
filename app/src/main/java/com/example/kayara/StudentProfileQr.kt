package com.example.kayara

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Smart campus pass QR: encodes a Univia web/app link with public displayed identity fields (never tokens or UIDs). */
object StudentProfileQr {
    const val BASE_ID_URL = "https://univia-app-sigma.vercel.app/id"

    fun appLink(name: String, studentId: String, course: String = "", year: String = "", ref: String = ""): String {
        val builder = Uri.parse(BASE_ID_URL).buildUpon()
        if (studentId.isNotBlank()) builder.appendQueryParameter("sid", studentId.trim())
        if (name.isNotBlank()) builder.appendQueryParameter("name", name.trim())
        if (course.isNotBlank()) builder.appendQueryParameter("course", course.trim())
        if (year.isNotBlank()) builder.appendQueryParameter("year", year.trim())
        val trimmedRef = ref.trim()
        if (trimmedRef.isNotBlank() && !trimmedRef.startsWith(BASE_ID_URL)) {
            builder.appendQueryParameter("ref", trimmedRef.take(240))
        }
        return builder.build().toString()
    }

    fun bitmap(
        name: String,
        studentId: String,
        campus: String,
        size: Int,
        course: String = "",
        year: String = "",
        ref: String = "",
    ): Bitmap {
        val content = appLink(name, studentId, course, year, ref)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 2,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
        val width = matrix.width
        val pixels = IntArray(width * matrix.height) { index ->
            if (matrix[index % width, index / width]) Color.rgb(23, 16, 68) else Color.WHITE
        }
        return Bitmap.createBitmap(pixels, width, matrix.height, Bitmap.Config.ARGB_8888)
    }
}
