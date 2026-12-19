package com.example.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ImageResizeMode(
    val label: String,
    val targetWidthPx: Int?,
    val targetHeightPx: Int?
) {
    ORIGINAL("Original Ratio", null, null),
    PASSPORT_35X45("Passport (413×531)", 413, 531),
    SIGNATURE_3X1("Signature (300×100)", 300, 100)
}

data class CompressedMediaResult(
    val compressedBytes: ByteArray,
    val originalBytes: Long,
    val width: Int,
    val height: Int,
    val jpegQuality: Int,
    val isPdf: Boolean = false,
    val pageCount: Int = 1
) {
    val compressedKb: Int get() = max(1, (compressedBytes.size + 512) / 1024)
    val originalKb: Int get() = if (originalBytes <= 0L) 0 else max(1, ((originalBytes + 512L) / 1024L).toInt())
    val savedPercent: Int
        get() = if (originalKb > 0 && originalKb > compressedKb) {
            (((originalKb - compressedKb) * 100f) / originalKb.toFloat()).roundToInt().coerceIn(1, 99)
        } else {
            0
        }
}

object DeviceImageCompressor {

    suspend fun compressImageToTargetKb(
        context: Context,
        sourceUri: Uri,
        targetKb: Int,
        maxDimensionPx: Int = 1400,
        resizeMode: ImageResizeMode = ImageResizeMode.ORIGINAL
    ): CompressedMediaResult = withContext(Dispatchers.IO) {
        val originalSize = queryFileSize(context, sourceUri)
        val rawDecoded = decodeScaledBitmap(context, sourceUri, maxDimensionPx)
            ?: throw IllegalStateException("Could not read selected image.")
        val decoded = applyResizeMode(rawDecoded, resizeMode)
        if (decoded !== rawDecoded) {
            rawDecoded.recycle()
        }

        val compressed = compressBitmapWithinBudget(decoded, targetKb)
        val result = CompressedMediaResult(
            compressedBytes = compressed.bytes,
            originalBytes = originalSize,
            width = compressed.width,
            height = compressed.height,
            jpegQuality = compressed.quality,
            isPdf = false,
            pageCount = 1
        )
        decoded.recycle()
        result
    }

    suspend fun createPdfFromImageUri(
        context: Context,
        sourceUri: Uri,
        targetKb: Int
    ): CompressedMediaResult = createPdfFromMultipleImageUris(
        context = context,
        sourceUris = listOf(sourceUri),
        targetKb = targetKb
    )

    suspend fun createPdfFromMultipleImageUris(
        context: Context,
        sourceUris: List<Uri>,
        targetKb: Int
    ): CompressedMediaResult = withContext(Dispatchers.IO) {
        if (sourceUris.isEmpty()) throw IllegalStateException("Select at least one photo.")
        val cappedUris = sourceUris.take(10)
        val totalOriginalBytes = cappedUris.sumOf { queryFileSize(context, it) }
        val pageCount = cappedUris.size
        val perPageBudgetKb = max(12, (targetKb - 10 * pageCount) / pageCount)

        val pdf = PdfDocument()
        var lastWidth = 595
        var lastHeight = 842
        var avgQuality = 0

        try {
            cappedUris.forEachIndexed { index, uri ->
                val raw = decodeScaledBitmap(context, uri, 1240)
                    ?: throw IllegalStateException("Could not read image #${index + 1}.")
                val compressed = compressBitmapWithinBudget(raw, perPageBudgetKb)
                raw.recycle()
                avgQuality += compressed.quality

                val pageBitmap = BitmapFactory.decodeByteArray(
                    compressed.bytes,
                    0,
                    compressed.bytes.size
                ) ?: throw IllegalStateException("Unable to encode page #${index + 1} into PDF.")

                val pageWidth = max(595, pageBitmap.width)
                val pageHeight = max(842, pageBitmap.height)
                lastWidth = pageWidth
                lastHeight = pageHeight

                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = pdf.startPage(pageInfo)
                val canvas: Canvas = page.canvas
                canvas.drawColor(Color.WHITE)

                val scale = min(
                    (pageWidth - 32f) / pageBitmap.width.toFloat(),
                    (pageHeight - 32f) / pageBitmap.height.toFloat()
                )
                val drawW = (pageBitmap.width * scale).roundToInt()
                val drawH = (pageBitmap.height * scale).roundToInt()
                val left = (pageWidth - drawW) / 2
                val top = (pageHeight - drawH) / 2
                canvas.drawBitmap(
                    pageBitmap,
                    null,
                    Rect(left, top, left + drawW, top + drawH),
                    null
                )
                pdf.finishPage(page)
                pageBitmap.recycle()
            }

            val pdfStream = ByteArrayOutputStream()
            pdf.writeTo(pdfStream)
            CompressedMediaResult(
                compressedBytes = pdfStream.toByteArray(),
                originalBytes = totalOriginalBytes,
                width = lastWidth,
                height = lastHeight,
                jpegQuality = max(15, avgQuality / pageCount),
                isPdf = true,
                pageCount = pageCount
            )
        } finally {
            pdf.close()
        }
    }

    /**
     * Real on-device PDF compressor using Android's native PdfRenderer + PdfDocument.
     * Renders each page onto a crisp white bitmap, compresses within per-page KB budget,
     * and writes a cleanly reduced PDF without uploading anything.
     */
    suspend fun compressExistingPdfToTargetKb(
        context: Context,
        pdfUri: Uri,
        targetKb: Int
    ): CompressedMediaResult = withContext(Dispatchers.IO) {
        val originalSize = queryFileSize(context, pdfUri)
        val pfd = context.contentResolver.openFileDescriptor(pdfUri, "r")
            ?: throw IllegalStateException("Could not open selected PDF file.")

        val pdfOut = PdfDocument()
        try {
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val totalPages = renderer.pageCount
                    if (totalPages <= 0) throw IllegalStateException("Selected PDF has 0 pages.")
                    val pagesToProcess = min(totalPages, 15)
                    val perPageBudgetKb = max(12, (targetKb - 10 * pagesToProcess) / pagesToProcess)

                    var outWidth = 595
                    var outHeight = 842
                    var qualitySum = 0

                    for (i in 0 until pagesToProcess) {
                        renderer.openPage(i).use { page ->
                            val maxRenderSide = if (pagesToProcess > 5) 1050f else 1280f
                            val scale = min(maxRenderSide / max(1, page.width), maxRenderSide / max(1, page.height))
                                .coerceIn(0.4f, 2.0f)
                            val bmpW = max(320, (page.width * scale).roundToInt())
                            val bmpH = max(320, (page.height * scale).roundToInt())
                            val rendered = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            Canvas(rendered).drawColor(Color.WHITE)
                            page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                            val compressed = compressBitmapWithinBudget(rendered, perPageBudgetKb)
                            rendered.recycle()
                            qualitySum += compressed.quality

                            val pageBmp = BitmapFactory.decodeByteArray(
                                compressed.bytes,
                                0,
                                compressed.bytes.size
                            ) ?: throw IllegalStateException("Failed to re-encode PDF page ${i + 1}.")

                            outWidth = pageBmp.width
                            outHeight = pageBmp.height
                            val outInfo = PdfDocument.PageInfo.Builder(outWidth, outHeight, i + 1).create()
                            val outPage = pdfOut.startPage(outInfo)
                            outPage.canvas.drawBitmap(pageBmp, 0f, 0f, null)
                            pdfOut.finishPage(outPage)
                            pageBmp.recycle()
                        }
                    }

                    val pdfStream = ByteArrayOutputStream()
                    pdfOut.writeTo(pdfStream)
                    CompressedMediaResult(
                        compressedBytes = pdfStream.toByteArray(),
                        originalBytes = originalSize,
                        width = outWidth,
                        height = outHeight,
                        jpegQuality = max(15, qualitySum / pagesToProcess),
                        isPdf = true,
                        pageCount = pagesToProcess
                    )
                }
            }
        } finally {
            pdfOut.close()
        }
    }

    /**
     * Zero-permission MediaStore export on Android 10+ (API 29+).
     * Returns null on Android 7-9 so the UI can trigger zero-permission SAF CreateDocument instead.
     */
    suspend fun saveToDeviceMediaStoreIfSupported(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        isPdf: Boolean
    ): Uri? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext null

        val resolver = context.contentResolver
        val collection = if (isPdf) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val relativePath = if (isPdf) {
            "${Environment.DIRECTORY_DOWNLOADS}/WebNexus"
        } else {
            "${Environment.DIRECTORY_PICTURES}/WebNexus"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, if (isPdf) "application/pdf" else "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = resolver.insert(collection, values) ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("Cannot write output file.")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    suspend fun createShareableCacheUri(
        context: Context,
        bytes: ByteArray,
        fileName: String
    ): Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared_media").apply {
            if (!exists()) mkdirs()
        }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000L }
            ?.forEach { it.delete() }
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    suspend fun writeBytesToUri(context: Context, targetUri: Uri, bytes: ByteArray) =
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("Unable to save file to selected location.")
        }

    private data class EncodedBitmap(
        val bytes: ByteArray,
        val width: Int,
        val height: Int,
        val quality: Int
    )

    private fun compressBitmapWithinBudget(source: Bitmap, targetKb: Int): EncodedBitmap {
        var workingBitmap = source
        var bestBytes = compressBitmapAtQuality(workingBitmap, 90)
        var bestQuality = 90
        val targetBytes = max(5, targetKb) * 1024

        if (bestBytes.size > targetBytes) {
            var low = 18
            var high = 92
            var foundUnderTarget = false
            while (low <= high) {
                val mid = (low + high) / 2
                val attempt = compressBitmapAtQuality(workingBitmap, mid)
                if (attempt.size <= targetBytes) {
                    bestBytes = attempt
                    bestQuality = mid
                    foundUnderTarget = true
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }

            var step = 0
            while (!foundUnderTarget && step < 6 && workingBitmap.width > 180 && workingBitmap.height > 180) {
                val nextW = max(160, (workingBitmap.width * 0.78f).roundToInt())
                val nextH = max(160, (workingBitmap.height * 0.78f).roundToInt())
                val scaled = Bitmap.createScaledBitmap(workingBitmap, nextW, nextH, true)
                if (workingBitmap !== source) {
                    workingBitmap.recycle()
                }
                workingBitmap = scaled

                var qLow = 20
                var qHigh = 86
                while (qLow <= qHigh) {
                    val mid = (qLow + qHigh) / 2
                    val attempt = compressBitmapAtQuality(workingBitmap, mid)
                    if (attempt.size <= targetBytes) {
                        bestBytes = attempt
                        bestQuality = mid
                        foundUnderTarget = true
                        qLow = mid + 1
                    } else {
                        qHigh = mid - 1
                    }
                }
                if (!foundUnderTarget) {
                    bestBytes = compressBitmapAtQuality(workingBitmap, 22)
                    bestQuality = 22
                }
                step++
            }
        }

        val outWidth = workingBitmap.width
        val outHeight = workingBitmap.height
        if (workingBitmap !== source) {
            workingBitmap.recycle()
        }
        return EncodedBitmap(bestBytes, outWidth, outHeight, bestQuality)
    }

    private fun applyResizeMode(source: Bitmap, mode: ImageResizeMode): Bitmap {
        val tw = mode.targetWidthPx ?: return source
        val th = mode.targetHeightPx ?: return source
        if (mode == ImageResizeMode.PASSPORT_35X45) {
            // Center-crop to exact target aspect ratio, then scale to 413x531
            val targetAspect = tw.toFloat() / th.toFloat()
            val srcAspect = source.width.toFloat() / max(1, source.height).toFloat()
            val cropW: Int
            val cropH: Int
            if (srcAspect > targetAspect) {
                cropH = source.height
                cropW = (cropH * targetAspect).roundToInt().coerceAtMost(source.width)
            } else {
                cropW = source.width
                cropH = (cropW / targetAspect).roundToInt().coerceAtMost(source.height)
            }
            val left = ((source.width - cropW) / 2).coerceAtLeast(0)
            val top = ((source.height - cropH) / 2).coerceAtLeast(0)
            val cropped = Bitmap.createBitmap(source, left, top, cropW, cropH)
            val scaled = Bitmap.createScaledBitmap(cropped, tw, th, true)
            if (cropped !== source) cropped.recycle()
            return scaled
        } else {
            // Signature: fit cleanly inside 300x100 on crisp white background without cutting edges
            val canvasBmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(canvasBmp)
            canvas.drawColor(Color.WHITE)
            val scale = min(tw.toFloat() / max(1, source.width), th.toFloat() / max(1, source.height))
            val drawW = max(1, (source.width * scale).roundToInt())
            val drawH = max(1, (source.height * scale).roundToInt())
            val left = (tw - drawW) / 2
            val top = (th - drawH) / 2
            canvas.drawBitmap(source, null, Rect(left, top, left + drawW, top + drawH), null)
            return canvasBmp
        }
    }

    private fun compressBitmapAtQuality(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(10, 100), out)
        return out.toByteArray()
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return runCatching {
                val source = ImageDecoder.createSource(resolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    if (w > maxDim || h > maxDim) {
                        val scale = min(maxDim.toFloat() / w, maxDim.toFloat() / h)
                        decoder.setTargetSize(
                            max(1, (w * scale).roundToInt()),
                            max(1, (h * scale).roundToInt())
                        )
                    }
                }
            }.getOrNull()
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun queryFileSize(context: Context, uri: Uri): Long {
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                afd.length.takeIf { it > 0L } ?: 0L
            } ?: 0L
        }.getOrDefault(0L)
    }
}
