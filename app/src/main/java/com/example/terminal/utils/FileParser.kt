package com.example.terminal.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

object FileParser {

    fun parseFile(file: File): ParsedData {
        if (!file.exists()) return ParsedData(error = "File not found")

        return when (file.extension.lowercase()) {
            "txt", "md", "xml", "json", "gradle", "properties", "kt", "java" -> {
                ParsedData(text = file.readText().take(50000)) // Increased limit to ~50KB
            }
            "pdf" -> {
                // Render first page as image for Vision AI
                val bitmap = renderPdfToBitmap(file)
                if (bitmap != null) {
                    ParsedData(image = bitmap)
                } else {
                    ParsedData(error = "Could not render PDF")
                }
            }
            "docx" -> {
                ParsedData(text = extractDocxText(file))
            }
            "xlsx" -> {
                ParsedData(text = extractXlsxText(file))
            }
            "jpg", "jpeg", "png", "webp" -> {
                // Use smart decoding to prevent OOM on large images
                val bitmap = decodeSampledBitmap(file, 1024, 1024)
                ParsedData(image = bitmap)
            }
            else -> ParsedData(error = " Unsupported file format: ${file.extension}")
        }
    }

    private fun decodeSampledBitmap(file: File, reqWidth: Int, reqHeight: Int): Bitmap? {
        // First decode with inJustDecodeBounds=true to check dimensions
        return try {
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.absolutePath, options)

            // Calculate inSampleSize
            options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight)

            // Decode bitmap with inSampleSize set
            options.inJustDecodeBounds = false
            BitmapFactory.decodeFile(file.absolutePath, options)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        val (height: Int, width: Int) = options.outHeight to options.outWidth
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            val halfHeight: Int = height / 2
            val halfWidth: Int = width / 2

            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    private fun renderPdfToBitmap(file: File): Bitmap? {
        return try {
            val fileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(fileDescriptor)
            
            if (renderer.pageCount > 0) {
                val page = renderer.openPage(0)
                // Render at high quality but constrained size if needed, sticking to page dimensions for now
                val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()
                renderer.close()
                fileDescriptor.close()
                bitmap
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // DOCX is a zipped XML. We can try to find document.xml
    private fun extractDocxText(file: File): String {
        return try {
            val zip = ZipFile(file)
            val entry = zip.getEntry("word/document.xml") ?: return "[Invalid DOCX]"
            val inputStream = zip.getInputStream(entry)
            val text = inputStream.bufferedReader().use { it.readText() }
            zip.close()
            // Strip XML tags for raw text (basic regex)
            text.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim().take(50000)
        } catch (e: Exception) {
            "Error reading DOCX: ${e.message}"
        }
    }

    // XLSX is also zipped XML. sharedStrings.xml contains the text.
    private fun extractXlsxText(file: File): String {
        return try {
            val zip = ZipFile(file)
            val entry = zip.getEntry("xl/sharedStrings.xml") ?: return "[Invalid XLSX or no text]"
            val inputStream = zip.getInputStream(entry)
            val text = inputStream.bufferedReader().use { it.readText() }
            zip.close()
            text.replace(Regex("<t>(.*?)</t>")) {
                it.groupValues[1] + ", "
            }.replace(Regex("<[^>]*>"), "").trim().take(50000)
        } catch (e: Exception) {
            "Error reading XLSX: ${e.message}"
        }
    }
}

data class ParsedData(
    val text: String? = null,
    val image: Bitmap? = null,
    val error: String? = null
)
