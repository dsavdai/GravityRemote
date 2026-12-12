package com.antigravity.remote.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 统一图片降采样解码与字节限额内存缓存工具（防全分辨率原图 OOM）：
 * - 按像素字节容量限额（最大 24 MB）管理 ImageBitmap；
 * - 使用 inJustDecodeBounds 计算 2 的幂次 inSampleSize，并在必要时二次等比缩放至 maxDimensionPx 以内；
 * - 内置纯字节安全 JPEG EXIF Orientation 解析与方向矫正，无需额外外部依赖；
 * - 强制在 Dispatchers.Default 异步执行解码。
 */
object ImageDecodeCache {
    private const val MAX_CACHE_KB = 24 * 1024 // 24 MB

    private val cacheLock = Any()
    private val cache = object : LruCache<String, ImageBitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            val bytes = value.width.toLong() * value.height.toLong() * 4L
            val kb = (bytes + 1023L) / 1024L
            return kb.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        }
    }

    private fun compositeKey(cacheKey: String, maxDimensionPx: Int): String =
        "$cacheKey|max=$maxDimensionPx"

    fun getCached(cacheKey: String, maxDimensionPx: Int): ImageBitmap? {
        synchronized(cacheLock) {
            return cache.get(compositeKey(cacheKey, maxDimensionPx))
        }
    }

    fun clear() {
        synchronized(cacheLock) {
            cache.evictAll()
        }
    }

    suspend fun decodeDownsampled(
        cacheKey: String,
        bytes: ByteArray,
        maxDimensionPx: Int
    ): ImageBitmap? {
        if (bytes.isEmpty() || maxDimensionPx <= 0) return null
        val fullKey = compositeKey(cacheKey, maxDimensionPx)
        synchronized(cacheLock) {
            cache.get(fullKey)?.let { return it }
        }

        val imageBitmap = withContext(Dispatchers.Default) {
            decodeBytesToBitmap(bytes, maxDimensionPx)?.asImageBitmap()
        } ?: return null

        synchronized(cacheLock) {
            cache.put(fullKey, imageBitmap)
        }
        return imageBitmap
    }

    fun decodeBytesToBitmap(bytes: ByteArray, maxDimensionPx: Int): Bitmap? {
        if (bytes.isEmpty() || maxDimensionPx <= 0) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            val sampleSize = calculateInSampleSize(srcW, srcH, maxDimensionPx)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            var decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null

            val orientation = parseJpegExifOrientation(bytes)
            decoded = applyExifOrientation(decoded, orientation)

            val curMax = max(decoded.width, decoded.height)
            if (curMax > maxDimensionPx) {
                val ratio = maxDimensionPx.toFloat() / curMax.toFloat()
                val targetW = (decoded.width * ratio).roundToInt().coerceAtLeast(1)
                val targetH = (decoded.height * ratio).roundToInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
                if (scaled !== decoded) {
                    decoded.recycle()
                }
                decoded = scaled
            }
            decoded
        } catch (_: OutOfMemoryError) {
            clear()
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun calculateInSampleSize(width: Int, height: Int, maxDimensionPx: Int): Int {
        if (width <= 0 || height <= 0 || maxDimensionPx <= 0) return 1
        val maxSide = max(width, height)
        var sample = 1
        while (maxSide / (sample * 2) >= maxDimensionPx) {
            sample *= 2
        }
        return sample
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        if (orientation <= 1) return bitmap
        val matrix = Matrix()
        when (orientation) {
            2 -> matrix.setScale(-1f, 1f)
            3 -> matrix.setRotate(180f)
            4 -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            5 -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            6 -> matrix.setRotate(90f)
            7 -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            8 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return try {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) {
                bitmap.recycle()
            }
            rotated
        } catch (_: OutOfMemoryError) {
            bitmap
        } catch (_: Exception) {
            bitmap
        }
    }

    /**
     * 零依赖安全解析 JPEG EXIF Orientation (Tag 0x0112)，支持大端 (MM) 与小端 (II) TIFF 头。
     * 非 JPEG、损坏数据或缺少方向标签时安全返回 1（Normal）。
     */
    internal fun parseJpegExifOrientation(bytes: ByteArray): Int {
        if (bytes.size < 12) return 1
        // JPEG SOI: 0xFF 0xD8
        if ((bytes[0].toInt() and 0xFF) != 0xFF || (bytes[1].toInt() and 0xFF) != 0xD8) return 1

        var offset = 2
        while (offset + 4 <= bytes.size) {
            if ((bytes[offset].toInt() and 0xFF) != 0xFF) return 1
            while (offset < bytes.size && (bytes[offset].toInt() and 0xFF) == 0xFF) {
                offset++
            }
            if (offset >= bytes.size) return 1
            val marker = bytes[offset].toInt() and 0xFF
            offset++

            // SOS (0xDA) 或 EOI (0xD9) 后进入图像数据段，停止查找
            if (marker == 0xDA || marker == 0xD9) return 1
            // 无长度字段的独立标记
            if (marker == 0x01 || marker in 0xD0..0xD7) continue

            if (offset + 2 > bytes.size) return 1
            val segLen = readU16BE(bytes, offset)
            if (segLen < 2 || offset + segLen > bytes.size) return 1

            // APP1 (0xE1) 且以 "Exif\0\0" 开头
            if (marker == 0xE1 && segLen >= 16) {
                val exifStart = offset + 2
                if (bytes[exifStart] == 'E'.code.toByte() &&
                    bytes[exifStart + 1] == 'x'.code.toByte() &&
                    bytes[exifStart + 2] == 'i'.code.toByte() &&
                    bytes[exifStart + 3] == 'f'.code.toByte() &&
                    bytes[exifStart + 4] == 0.toByte() &&
                    bytes[exifStart + 5] == 0.toByte()
                ) {
                    val tiffStart = exifStart + 6
                    val segEnd = offset + segLen
                    return parseTiffOrientation(bytes, tiffStart, segEnd)
                }
            }
            offset += segLen
        }
        return 1
    }

    private fun parseTiffOrientation(bytes: ByteArray, tiffStart: Int, limit: Int): Int {
        if (tiffStart + 8 > limit) return 1
        val b0 = bytes[tiffStart].toInt() and 0xFF
        val b1 = bytes[tiffStart + 1].toInt() and 0xFF
        val littleEndian = when {
            b0 == 0x49 && b1 == 0x49 -> true  // "II"
            b0 == 0x4D && b1 == 0x4D -> false // "MM"
            else -> return 1
        }
        val magic = readU16(bytes, tiffStart + 2, littleEndian)
        if (magic != 0x002A) return 1

        val ifdOffset = readU32(bytes, tiffStart + 4, littleEndian)
        if (ifdOffset < 8L || tiffStart + ifdOffset + 2 > limit) return 1

        val ifdStart = tiffStart + ifdOffset.toInt()
        val entryCount = readU16(bytes, ifdStart, littleEndian)
        var cursor = ifdStart + 2
        for (i in 0 until entryCount) {
            if (cursor + 12 > limit) break
            val tag = readU16(bytes, cursor, littleEndian)
            if (tag == 0x0112) {
                val value = readU16(bytes, cursor + 8, littleEndian)
                return if (value in 1..8) value else 1
            }
            cursor += 12
        }
        return 1
    }

    private fun readU16BE(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun readU16(bytes: ByteArray, offset: Int, littleEndian: Boolean): Int {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        return if (littleEndian) (b1 shl 8) or b0 else (b0 shl 8) or b1
    }

    private fun readU32(bytes: ByteArray, offset: Int, littleEndian: Boolean): Long {
        val b0 = (bytes[offset].toInt() and 0xFF).toLong()
        val b1 = (bytes[offset + 1].toInt() and 0xFF).toLong()
        val b2 = (bytes[offset + 2].toInt() and 0xFF).toLong()
        val b3 = (bytes[offset + 3].toInt() and 0xFF).toLong()
        return if (littleEndian) {
            (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
        } else {
            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
    }
}
