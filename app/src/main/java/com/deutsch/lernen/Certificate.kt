package com.deutsch.lernen

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Completion certificate for a Lernreise level: A4-landscape PDF, shared through the system share sheet. */
object Certificate {
    fun share(context: Context, learnerName: String, levelId: String, levelName: String, topicCount: Int) {
        val dir = File(context.cacheDir, "certs").apply { mkdirs() }
        val file = File(dir, "Zertifikat-$levelId.pdf")
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(842, 595, 1).create())
        val c = page.canvas
        val border = Paint().apply { color = Color.rgb(201, 162, 39); style = Paint.Style.STROKE; strokeWidth = 6f }
        c.drawRect(24f, 24f, 818f, 571f, border)
        fun text(s: String, y: Float, size: Float, bold: Boolean, color: Int) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color; textAlign = Paint.Align.CENTER
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            c.drawText(s, 421f, y, p)
        }
        val ink = Color.rgb(40, 40, 50)
        text("ZERTIFIKAT", 120f, 44f, true, Color.rgb(201, 162, 39))
        text("Deutsch Lernen", 155f, 20f, false, ink)
        text("Hiermit wird bestätigt, dass", 230f, 18f, false, ink)
        text(learnerName, 285f, 38f, true, ink)
        text("alle $topicCount Themen der Stufe $levelId", 340f, 20f, false, ink)
        text(levelName, 375f, 24f, true, ink)
        text("erfolgreich abgeschlossen hat.", 410f, 18f, false, ink)
        text(SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY).format(Date()), 500f, 16f, false, ink)
        doc.finishPage(page)
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Zertifikat teilen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
