package com.example.peak.ui.image

import android.graphics.Bitmap
import coil.size.Size
import coil.transform.Transformation

/**
 * Lightweight Coil Bitmap Transformation for movie and studio logos rendered over dark backdrops/scrims:
 * 1. Trims invisible transparent PNG padding (alpha > 15) so logos sit flush with row/card baselines.
 * 2. Detects genuinely near-black monochrome logos (alpha > 80, perceived luminance < 60,
 *    average chroma/saturation < 24, and < 8% noticeably colored pixels) and recolors them
 *    to crisp white (#FFFFFF) while preserving each pixel's original alpha channel. Colored logos
 *    (red, blue, gold, brown, etc.) are left untouched in full color.
 * 3. Detects monochrome white-halo/smudged logos (low average saturation with significant dark core
 *    and bright halo pixels, e.g. black lettering on a white smudge) and inverts luminance
 *    (255 - r, 255 - g, 255 - b, preserving alpha) into crisp white lettering with a dark shadow.
 * 4. When [liftDarkInkOnColoredLogos] is enabled (studio logos), selectively lifts dark neutral ink
 *    pixels (luminance < 80, chroma < 32) to crisp white while preserving saturated brand colors
 *    (e.g. red MARVEL box alongside black STUDIOS lettering).
 */
class LogoLegibilityTransformation(
    private val liftDarkInkOnColoredLogos: Boolean = false
) : Transformation {

    override val cacheKey: String = if (liftDarkInkOnColoredLogos) STUDIO_CACHE_KEY else CACHE_KEY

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
        var saturationSum = 0.0
        var luminanceSampleCount = 0
        var coloredPixelCount = 0
        var darkCoreCount = 0
        var brightHaloCount = 0
        var opaquePixelCount = 0
        var darkNeutralInkCount = 0

        // Single pass over [minY..maxY] to compute horizontal tight bounds, luminance, chroma, and halo stats
        for (y in minY..maxY) {
            safeInput.getPixels(row, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                val pixel = row[x]
                val alpha = (pixel ushr 24) and 0xFF
                if (alpha > TRIM_ALPHA_THRESHOLD) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x

                    val needInkStats = liftDarkInkOnColoredLogos && alpha > DARK_INK_ALPHA_THRESHOLD
                    val needLumaStats = alpha > LUMINANCE_ALPHA_THRESHOLD
                    if (needInkStats || needLumaStats) {
                        val r = (pixel ushr 16) and 0xFF
                        val g = (pixel ushr 8) and 0xFF
                        val b = pixel and 0xFF
                        val luminance = 0.299 * r + 0.587 * g + 0.114 * b
                        val chroma = maxOf(r, g, b) - minOf(r, g, b)

                        if (needInkStats) {
                            opaquePixelCount++
                            if (luminance < DARK_INK_LUMINANCE_THRESHOLD && chroma < DARK_INK_MAX_CHROMA) {
                                darkNeutralInkCount++
                            }
                        }

                        if (needLumaStats) {
                            luminanceSum += luminance
                            saturationSum += chroma
                            luminanceSampleCount++
                            if (chroma >= COLORED_PIXEL_CHROMA_THRESHOLD) {
                                coloredPixelCount++
                            }
                            if (luminance < DARK_CORE_LUMINANCE_THRESHOLD) {
                                darkCoreCount++
                            } else if (luminance > BRIGHT_HALO_LUMINANCE_THRESHOLD) {
                                brightHaloCount++
                            }
                        }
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

        // Step 2 — Classify monochrome dark logos, monochrome white-halo logos, and mixed-color dark ink
        val avgLuminance = if (luminanceSampleCount > 0) (luminanceSum / luminanceSampleCount).toFloat() else 255f
        val avgSaturation = if (luminanceSampleCount > 0) (saturationSum / luminanceSampleCount).toFloat() else 255f
        val coloredRatio = if (luminanceSampleCount > 0) coloredPixelCount.toFloat() / luminanceSampleCount else 1f
        val darkRatio = if (luminanceSampleCount > 0) darkCoreCount.toFloat() / luminanceSampleCount else 0f
        val brightRatio = if (luminanceSampleCount > 0) brightHaloCount.toFloat() / luminanceSampleCount else 0f
        val darkNeutralInkRatio =
            if (opaquePixelCount > 0) darkNeutralInkCount.toFloat() / opaquePixelCount else 0f

        val isMonochrome = avgSaturation < MONOCHROME_MAX_AVG_SATURATION &&
            coloredRatio < MONOCHROME_MAX_COLORED_RATIO
        val isDarkLogo = luminanceSampleCount > 0 &&
            avgLuminance < DARK_LUMINANCE_THRESHOLD &&
            avgSaturation < DARK_MAX_AVG_SATURATION &&
            coloredRatio < MONOCHROME_MAX_COLORED_RATIO
        val isMonochromeWhiteHaloLogo = !isDarkLogo &&
            luminanceSampleCount > 0 &&
            isMonochrome &&
            darkRatio >= MONOCHROME_MIN_DARK_RATIO &&
            brightRatio >= MONOCHROME_MIN_BRIGHT_RATIO
        val shouldLiftDarkInk = liftDarkInkOnColoredLogos &&
            !isDarkLogo &&
            !isMonochromeWhiteHaloLogo &&
            opaquePixelCount > 0 &&
            darkNeutralInkRatio >= DARK_INK_MIN_RATIO

        if (!isDarkLogo && !isMonochromeWhiteHaloLogo && !shouldLiftDarkInk) {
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
                outRow[x] = if (alpha == 0) {
                    0
                } else if (isDarkLogo) {
                    alpha or WHITE_RGB_MASK
                } else if (shouldLiftDarkInk) {
                    val r = (pixel ushr 16) and 0xFF
                    val g = (pixel ushr 8) and 0xFF
                    val b = pixel and 0xFF
                    val luminance = 0.299 * r + 0.587 * g + 0.114 * b
                    val chroma = maxOf(r, g, b) - minOf(r, g, b)
                    if (luminance < DARK_INK_LUMINANCE_THRESHOLD && chroma < DARK_INK_MAX_CHROMA) {
                        alpha or WHITE_RGB_MASK
                    } else {
                        pixel
                    }
                } else {
                    val invR = 255 - ((pixel ushr 16) and 0xFF)
                    val invG = 255 - ((pixel ushr 8) and 0xFF)
                    val invB = 255 - (pixel and 0xFF)
                    alpha or (invR shl 16) or (invG shl 8) or invB
                }
            }
            output.setPixels(outRow, 0, cropWidth, 0, y, cropWidth, 1)
        }
        if (safeInput !== input) safeInput.recycle()
        return output
    }

    override fun equals(other: Any?): Boolean =
        other is LogoLegibilityTransformation &&
            other.liftDarkInkOnColoredLogos == liftDarkInkOnColoredLogos

    override fun hashCode(): Int = cacheKey.hashCode()

    private companion object {
        const val CACHE_KEY = "peak_logo_legibility_v3"
        const val STUDIO_CACHE_KEY = "peak_logo_legibility_v3_studio"
        const val TRIM_ALPHA_THRESHOLD = 15
        const val LUMINANCE_ALPHA_THRESHOLD = 80
        const val DARK_LUMINANCE_THRESHOLD = 60f
        const val DARK_MAX_AVG_SATURATION = 24f
        const val COLORED_PIXEL_CHROMA_THRESHOLD = 36
        const val MONOCHROME_MAX_COLORED_RATIO = 0.08f
        const val DARK_CORE_LUMINANCE_THRESHOLD = 60.0
        const val BRIGHT_HALO_LUMINANCE_THRESHOLD = 200.0
        const val MONOCHROME_MAX_AVG_SATURATION = 26f
        const val MONOCHROME_MIN_DARK_RATIO = 0.18f
        const val MONOCHROME_MIN_BRIGHT_RATIO = 0.15f
        const val DARK_INK_ALPHA_THRESHOLD = 20
        const val DARK_INK_LUMINANCE_THRESHOLD = 80.0
        const val DARK_INK_MAX_CHROMA = 32
        const val DARK_INK_MIN_RATIO = 0.05f
        const val ALPHA_MASK = 0xFF000000.toInt()
        const val WHITE_RGB_MASK = 0x00FFFFFF
    }
}
