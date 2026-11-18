package com.example.kayara

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Plain displayed identity only: never includes an auth token, account UID or private URL. */
object StudentProfileQr {
    fun bitmap(name: String, studentId: String, campus: String, size: Int): Bitmap {
        val content = "$name\nStudent ID: $studentId\n$campus"
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 4,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
        val width = matrix.width
        val pixels = IntArray(width * matrix.height) { index ->
            if (matrix[index % width, index / width]) Color.rgb(17, 19, 79) else Color.WHITE
        }
        return Bitmap.createBitmap(pixels, width, matrix.height, Bitmap.Config.ARGB_8888)
    }
}
