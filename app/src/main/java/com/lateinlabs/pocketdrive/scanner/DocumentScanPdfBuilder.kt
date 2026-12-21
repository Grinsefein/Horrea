package com.lateinlabs.pocketdrive.scanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream

enum class ScanFilter(val label: String) {
    ORIGINAL("Original"),
    DOCUMENT_BW("B&W"),
    HIGH_CONTRAST("Crisp"),
    COLOR_BOOST("Vivid")
}

data class ScannedPageDraft(
    val id: String,
    val imageFile: File,
    val rotationDegrees: Int = 0,
    val filter: ScanFilter = ScanFilter.ORIGINAL,
    val cropInsetFraction: Float = 0f // 0f..0.2f symmetric border trim
)

/**
 * Pure-FOSS multi-page PDF builder using Android's native Bitmap, ColorMatrix,
 * and PdfDocument APIs (no proprietary ML Kit or native computer-vision blobs).
 */
object DocumentScanPdfBuilder {

    fun renderFilteredBitmap(
        source: Bitmap,
        rotationDegrees: Int,
        filter: ScanFilter,
        cropInsetFraction: Float = 0f
    ): Bitmap {
        val inset = cropInsetFraction.coerceIn(0f, 0.25f)
        val cropX = (source.width * inset).toInt().coerceAtLeast(0)
        val cropY = (source.height * inset).toInt().coerceAtLeast(0)
        val cropW = (source.width - cropX * 2).coerceAtLeast(1)
        val cropH = (source.height - cropY * 2).coerceAtLeast(1)

        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        val rotated = if (cropX > 0 || cropY > 0 || normalizedRotation != 0) {
            val matrix = Matrix().apply { postRotate(normalizedRotation.toFloat()) }
            Bitmap.createBitmap(source, cropX, cropY, cropW, cropH, matrix, true)
        } else {
            source
        }

        if (filter == ScanFilter.ORIGINAL) {
            return rotated
        }

        val out = Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.colorFilter = ColorMatrixColorFilter(colorMatrixFor(filter))
        canvas.drawBitmap(rotated, 0f, 0f, paint)
        return out
    }

    fun colorMatrixFor(filter: ScanFilter): ColorMatrix = when (filter) {
        ScanFilter.ORIGINAL -> ColorMatrix()
        ScanFilter.DOCUMENT_BW -> {
            val gray = ColorMatrix().apply { setSaturation(0f) }
            val contrast = ColorMatrix(
                floatArrayOf(
                    1.65f, 0f, 0f, 0f, -65f,
                    0f, 1.65f, 0f, 0f, -65f,
                    0f, 0f, 1.65f, 0f, -65f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            gray.postConcat(contrast)
            gray
        }
        ScanFilter.HIGH_CONTRAST -> ColorMatrix(
            floatArrayOf(
                1.35f, 0f, 0f, 0f, -24f,
                0f, 1.35f, 0f, 0f, -24f,
                0f, 0f, 1.35f, 0f, -24f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        ScanFilter.COLOR_BOOST -> {
            val boost = ColorMatrix().apply { setSaturation(1.35f) }
            val lift = ColorMatrix(
                floatArrayOf(
                    1.12f, 0f, 0f, 0f, 8f,
                    0f, 1.12f, 0f, 0f, 8f,
                    0f, 0f, 1.12f, 0f, 8f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            boost.postConcat(lift)
            boost
        }
    }

    /**
     * Writes all scanned pages into a standard multi-page PDF at [outputFile].
     * Uses A4-proportioned logical dimensions (595x842 pt for portrait, 842x595 pt for landscape).
     */
    fun buildPdfFromPages(
        pages: List<ScannedPageDraft>,
        outputFile: File
    ): Result<File> = runCatching {
        require(pages.isNotEmpty()) { "Capture at least one page before saving" }
        val document = PdfDocument()
        try {
            pages.forEachIndexed { index, draft ->
                val raw = decodeBoundedBitmap(draft.imageFile, maxDim = 2000)
                    ?: error("Unable to decode page ${index + 1}")
                val processed = renderFilteredBitmap(
                    source = raw,
                    rotationDegrees = draft.rotationDegrees,
                    filter = draft.filter,
                    cropInsetFraction = draft.cropInsetFraction
                )
                val isLandscape = processed.width > processed.height
                val pageWidth = if (isLandscape) 842 else 595
                val pageHeight = if (isLandscape) 595 else 842
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = document.startPage(pageInfo)
                val canvas = page.canvas
                canvas.drawColor(android.graphics.Color.WHITE)

                val margin = 16
                val availW = (pageWidth - margin * 2).toFloat()
                val availH = (pageHeight - margin * 2).toFloat()
                val scale = minOf(availW / processed.width, availH / processed.height)
                val drawW = (processed.width * scale).toInt()
                val drawH = (processed.height * scale).toInt()
                val left = (pageWidth - drawW) / 2
                val top = (pageHeight - drawH) / 2
                val dst = Rect(left, top, left + drawW, top + drawH)
                canvas.drawBitmap(processed, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))

                document.finishPage(page)
                if (processed !== raw) processed.recycle()
                raw.recycle()
            }
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { out ->
                document.writeTo(out)
            }
            outputFile
        } finally {
            document.close()
        }
    }

    /**
     * Convenience overload for unit tests and in-memory bitmap pipelines.
     */
    fun buildPdfFromBitmaps(
        bitmaps: List<Bitmap>,
        outputFile: File,
        filter: ScanFilter = ScanFilter.ORIGINAL
    ): Result<File> = runCatching {
        require(bitmaps.isNotEmpty()) { "Provide at least one bitmap" }
        val document = PdfDocument()
        try {
            bitmaps.forEachIndexed { index, raw ->
                val processed = renderFilteredBitmap(raw, 0, filter)
                val isLandscape = processed.width > processed.height
                val pageWidth = if (isLandscape) 842 else 595
                val pageHeight = if (isLandscape) 595 else 842
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = document.startPage(pageInfo)
                val canvas = page.canvas
                canvas.drawColor(android.graphics.Color.WHITE)
                val scale = minOf(
                    (pageWidth - 32f) / processed.width,
                    (pageHeight - 32f) / processed.height
                )
                val drawW = (processed.width * scale).toInt()
                val drawH = (processed.height * scale).toInt()
                val left = (pageWidth - drawW) / 2
                val top = (pageHeight - drawH) / 2
                canvas.drawBitmap(processed, null, Rect(left, top, left + drawW, top + drawH), Paint(Paint.FILTER_BITMAP_FLAG))
                document.finishPage(page)
                if (processed !== raw) processed.recycle()
            }
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { document.writeTo(it) }
            outputFile
        } finally {
            document.close()
        }
    }

    private fun decodeBoundedBitmap(file: File, maxDim: Int): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }
}
