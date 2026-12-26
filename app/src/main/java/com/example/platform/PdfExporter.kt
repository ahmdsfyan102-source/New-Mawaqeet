package com.example.platform

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.data.local.MedicationEntity
import com.example.data.local.MedicationPersonEntity
import java.io.File

/**
 * Generates local offline PDF summaries for Medications using Android's native PdfDocument API.
 */
object PdfExporter {
    fun exportMedicationsPdf(
        context: Context,
        medications: List<MedicationEntity>,
        people: List<MedicationPersonEntity>
    ): File? {
        return try {
            val peopleMap = people.associateBy { it.id }
            val doc = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas

            val titlePaint = Paint().apply {
                color = Color.parseColor("#3C1810")
                textSize = 20f
                isFakeBoldText = true
                textAlign = Paint.Align.RIGHT
            }
            val headPaint = Paint().apply {
                color = Color.parseColor("#3C1810")
                textSize = 14f
                isFakeBoldText = true
                textAlign = Paint.Align.RIGHT
            }
            val bodyPaint = Paint().apply {
                color = Color.parseColor("#4E2C1E")
                textSize = 11.5f
                textAlign = Paint.Align.RIGHT
            }
            val goldPaint = Paint().apply {
                color = Color.parseColor("#C0903C")
                strokeWidth = 2f
            }

            val rightX = 555f
            var y = 54f
            canvas.drawText("مواقيت — سجل الأدوية المحلي", rightX, y, titlePaint)
            y += 14f
            canvas.drawLine(40f, y, rightX, y, goldPaint)
            y += 22f
            canvas.drawText("ملاحظة: هذه البيانات مُدخلة من قِبل المستخدم للتنظيم والتذكير فقط.", rightX, y, bodyPaint)
            y += 26f

            if (medications.isEmpty()) {
                canvas.drawText("لا توجد أدوية مسجلة حالياً.", rightX, y, bodyPaint)
            } else {
                medications.forEachIndexed { idx, med ->
                    if (y > 780f) return@forEachIndexed
                    val names = med.personIdsCsv.split(",")
                        .mapNotNull { it.toLongOrNull() }
                        .mapNotNull { peopleMap[it]?.name }
                        .joinToString("، ")
                        .ifBlank { "غير محدد" }
                    canvas.drawText("${idx + 1}. ${med.name} — ${med.doseText}", rightX, y, headPaint)
                    y += 18f
                    canvas.drawText("المستخدمون: $names | البداية: ${med.startDateIso}", rightX, y, bodyPaint)
                    y += 16f
                    canvas.drawText("النمط: ${med.schedulePattern} | الأوقات: ${med.exactTimesCsv}", rightX, y, bodyPaint)
                    y += 16f
                    if (med.instructions.isNotBlank()) {
                        canvas.drawText("التعليمات: ${med.instructions}", rightX, y, bodyPaint)
                        y += 16f
                    }
                    if (med.notes.isNotBlank()) {
                        canvas.drawText("ملاحظات: ${med.notes}", rightX, y, bodyPaint)
                        y += 16f
                    }
                    canvas.drawLine(80f, y, rightX, y, goldPaint.apply { alpha = 80 })
                    y += 18f
                }
            }

            doc.finishPage(page)
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(exportDir, "mawaqeet_medications.pdf")
            outFile.outputStream().use { doc.writeTo(it) }
            doc.close()
            outFile
        } catch (_: Exception) {
            null
        }
    }

    fun exportArabicTextPdf(
        context: Context,
        title: String,
        lines: List<String>,
        fileName: String
    ): File? {
        return try {
            val doc = PdfDocument()
            val titlePaint = Paint().apply {
                color = Color.parseColor("#3C1810")
                textSize = 18f
                isFakeBoldText = true
                textAlign = Paint.Align.RIGHT
            }
            val bodyPaint = Paint().apply {
                color = Color.parseColor("#4E2C1E")
                textSize = 11.5f
                textAlign = Paint.Align.RIGHT
            }
            val goldPaint = Paint().apply {
                color = Color.parseColor("#C0903C")
                strokeWidth = 2f
            }

            var pageNumber = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
            var canvas = page.canvas
            val rightX = 555f
            var y = 52f
            canvas.drawText(title, rightX, y, titlePaint)
            y += 12f
            canvas.drawLine(40f, y, rightX, y, goldPaint)
            y += 24f

            lines.forEach { rawLine ->
                val wrapped = rawLine.chunked(78).ifEmpty { listOf("") }
                wrapped.forEach { seg ->
                    if (y > 790f) {
                        doc.finishPage(page)
                        pageNumber++
                        page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
                        canvas = page.canvas
                        y = 52f
                    }
                    canvas.drawText(seg, rightX, y, bodyPaint)
                    y += 18f
                }
            }

            doc.finishPage(page)
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9_.-]"), "_").ifBlank { "export.pdf" }
            val outFile = File(exportDir, if (safeName.endsWith(".pdf")) safeName else "$safeName.pdf")
            outFile.outputStream().use { doc.writeTo(it) }
            doc.close()
            outFile
        } catch (_: Exception) {
            null
        }
    }

    fun sharePdf(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "مشاركة ملف الأدوية (PDF)"))
    }
}
