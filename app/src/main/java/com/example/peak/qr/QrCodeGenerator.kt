package com.example.peak.qr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

object QrCodeGenerator {
    fun generateRoundedQrCode(
        content: String,
        size: Int = 512,
        moduleColor: Int = Color.BLACK,
        backgroundColor: Int = Color.TRANSPARENT,
        cornerRadius: Float = 10f
    ): Bitmap? {
        try {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 1
            )

            val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
            val width = bitMatrix.width
            val height = bitMatrix.height
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(backgroundColor)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = moduleColor }
            val moduleWidth = width / bitMatrix.width.toFloat()
            val moduleHeight = height / bitMatrix.height.toFloat()

            for (x in 0 until bitMatrix.width) {
                for (y in 0 until bitMatrix.height) {
                    if (bitMatrix[x, y]) {
                        val rect = RectF(
                            x * moduleWidth,
                            y * moduleHeight,
                            (x + 1) * moduleWidth,
                            (y + 1) * moduleHeight
                        )
                        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)
                    }
                }
            }
            return bitmap
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }
}