package com.example.peak.ui.image

import android.graphics.Bitmap
import coil.size.Size
import coil.transform.Transformation

/**
 * Lightweight Coil Bitmap Transformation for movie logos rendered over dark backdrops/scrims:
 * 1. Trims invisible transparent PNG padding (alpha > 15) so logos sit flush with row/card baselines.
 * 2. Detects predominantly dark/black logos (alpha > 80, perceived luminance < 68) and recolors them
 *    to crisp white (#FFFFFF) while preserving each pixel's original alpha channel.
 */
class LogoLegibilityTransformation : Transformation {

    override val cacheKey: String = CACHE_KEY

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val width = input.width
        val height = input.height
        if (width <= 0 || height <= 0) return input

        val safeInput = if (input.config == Bitmap.Config.HARDWARE || input.config != Bitmap.Config.ARGB_8888) {
            input.copy(Bitmap.Config.ARGB_8888, false) ?: return input
        } else {
            input
        }

        val row = IntArray(width)

        // Step 1 — Trim invisible PNG padding (alpha > 15)
        var minY = height
        for (y in 0 until height) {
            safeInput.getPixels(row, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                if (((row[x] ushr 24) and 0xFF) > TRIM_ALPHA_THRESHOLD) {
                    minY = y
                    break
                }
            }
            if (minY != height) break
        }

        if (minY == height) {
            if (safeInput !== input) safeInput.recycle()
            return input
        }

        var maxY = -1
        for (y in height - 1 downTo minY) {
            safeInput.getPixels(row, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                if (((row[x] ushr 24) and 0xFF) > TRIM_ALPHA_THRESHOLD) {
                    maxY = y
                    break
                }
            }
            if (maxY != -1) break
        }

        if (maxY < minY) {
            if (safeInput !== input) safeInput.recycle()
            return input
        }

        var minX = width
        var maxX = -1
        var luminanceSum = 0.0
        var luminanceSampleCount = 0

        // Single pass over [minY..maxY] to compute horizontal tight bounds AND perceived luminance
        for (y in minY..maxY) {
            safeInput.getPixels(row, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                val pixel = row[x]
                val alpha = (pixel ushr 24) and 0xFF
                if (alpha > TRIM_ALPHA_THRESHOLD) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x

                    if (alpha > LUMINANCE_ALPHA_THRESHOLD) {
                        val r = (pixel ushr 16) and 0xFF
                        val g = (pixel ushr 8) and 0xFF
                        val b = pixel and 0xFF
                        luminanceSum += 0.299 * r + 0.587 * g + 0.114 * b
                        luminanceSampleCount++
                    }
                }
            }
        }

        if (minX > maxX) {
            if (safeInput !== input) safeInput.recycle()
            return input
        }

        val cropWidth = maxX - minX + 1
        val cropHeight = maxY - minY + 1
        val isAlreadyTight = minX == 0 && minY == 0 && cropWidth == width && cropHeight == height

        // Step 2 — Auto-invert dark/black logos to crisp #FFFFFF preserving original alpha
        val isDarkLogo = luminanceSampleCount > 0 &&
            (luminanceSum / luminanceSampleCount).toFloat() < DARK_LUMINANCE_THRESHOLD

        if (!isDarkLogo) {
            if (isAlreadyTight) {
                if (safeInput !== input) safeInput.recycle()
                return input
            }
            val cropped = Bitmap.createBitmap(safeInput, minX, minY, cropWidth, cropHeight)
            if (safeInput !== input) safeInput.recycle()
            return cropped
        }

        val output = Bitmap.createBitmap(cropWidth, cropHeight, Bitmap.Config.ARGB_8888)
        val outRow = if (cropWidth == width) row else IntArray(cropWidth)
        for (y in 0 until cropHeight) {
            safeInput.getPixels(outRow, 0, cropWidth, minX, minY + y, cropWidth, 1)
            for (x in 0 until cropWidth) {
                val pixel = outRow[x]
                val alpha = pixel and ALPHA_MASK
                outRow[x] = if (alpha != 0) alpha or WHITE_RGB_MASK else 0
            }
            output.setPixels(outRow, 0, cropWidth, 0, y, cropWidth, 1)
        }
        if (safeInput !== input) safeInput.recycle()
        return output
    }

    override fun equals(other: Any?): Boolean = other is LogoLegibilityTransformation

    override fun hashCode(): Int = CACHE_KEY.hashCode()

    private companion object {
        const val CACHE_KEY = "peak_logo_legibility_v1"
        const val TRIM_ALPHA_THRESHOLD = 15
        const val LUMINANCE_ALPHA_THRESHOLD = 80
        const val DARK_LUMINANCE_THRESHOLD = 68f
        const val ALPHA_MASK = 0xFF000000.toInt()
        const val WHITE_RGB_MASK = 0x00FFFFFF
    }
}
