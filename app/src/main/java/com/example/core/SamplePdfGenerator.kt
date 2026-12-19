package com.example.core

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import kotlin.math.cos
import kotlin.math.sin

object SamplePdfGenerator {

    fun ensureSamplePdf(context: Context): File {
        val docsDir = File(context.filesDir, "samples").apply { mkdirs() }
        val file = File(docsDir, "ElgazzarPDF_Demo.pdf")
        if (file.exists() && file.length() > 4096) return file

        val pdf = PdfDocument()
        try {
            drawPage1Cover(pdf)
            drawPage2Geometry(pdf)
            drawPage3AlgebraGraph(pdf)
            drawPage4ProjectorGuide(pdf)

            FileOutputStream(file).use { out ->
                pdf.writeTo(out)
            }
        } finally {
            pdf.close()
        }
        return file
    }

    private fun drawPage1Cover(pdf: PdfDocument) {
        val pageInfo = PdfDocument.PageInfo.Builder(1280, 720, 1).create()
        val page = pdf.startPage(pageInfo)
        val c = page.canvas

        c.drawColor(Color.parseColor("#0F172A"))

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
        }
        c.drawRoundRect(RectF(64f, 64f, 1216f, 656f), 28f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#151C2C")
        })
        c.drawRoundRect(RectF(64f, 64f, 1216f, 80f), 8f, 8f, accentPaint)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0E9F6E") }
        c.drawRoundRect(RectF(870f, 125f, 1150f, 178f), 24f, 24f, badgePaint)

        val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        c.drawText("ملف تجريبي تفاعلي", 1010f, 160f, badgeText)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textSize = 54f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("Elgazzar PDF — العرض التقديمي الذكي", 1150f, 280f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 30f
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("مصمم للبروجكتور الذكي HY300A والهواتف الحديثة بدون إنترنت", 1150f, 345f, subPaint)

        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            style = Paint.Style.FILL
        }
        val boxStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val items = listOf(
            "1. تقليب سريع بالريموت D-Pad مع استهلاك منخفض للذاكرة (1GB RAM)",
            "2. أدوات الشرح والرياضيات: مسطرة، منقلة، فرجار، راسم دوال وشبكة",
            "3. بث الشاشة والملفات والريموت عبر نقطة الاتصال Hotspot فقط"
        )
        items.forEachIndexed { idx, line ->
            val top = 400f + idx * 72f
            val rect = RectF(130f, top, 1150f, top + 56f)
            c.drawRoundRect(rect, 14f, 14f, boxPaint)
            c.drawRoundRect(rect, 14f, 14f, boxStroke)
            c.drawText(
                line,
                1125f,
                top + 37f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#E2E8F0")
                    textSize = 25f
                    textAlign = Paint.Align.RIGHT
                }
            )
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 22f
            textAlign = Paint.Align.LEFT
        }
        c.drawText("Elgazzar PDF • 1 / 4", 100f, 625f, footerPaint)
        pdf.finishPage(page)
    }

    private fun drawPage2Geometry(pdf: PdfDocument) {
        val pageInfo = PdfDocument.PageInfo.Builder(1280, 720, 2).create()
        val page = pdf.startPage(pageInfo)
        val c = page.canvas
        c.drawColor(Color.WHITE)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("مسألة هندسية: نظرية فيثاغورس والزوايا", 1200f, 88f, headerPaint)

        val divider = Paint().apply { color = Color.parseColor("#2563EB"); strokeWidth = 5f }
        c.drawLine(80f, 112f, 1200f, 112f, divider)

        // Draw crisp right triangle ABC
        val triPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DBEAFE")
            style = Paint.Style.FILL
        }
        val path = Path().apply {
            moveTo(180f, 560f)
            lineTo(580f, 560f)
            lineTo(180f, 240f)
            close()
        }
        c.drawPath(path, fillPaint)
        c.drawPath(path, triPaint)

        // Right angle square marker
        val anglePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EF4444")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        c.drawRect(180f, 520f, 220f, 560f, anglePaint)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        c.drawText("A", 150f, 235f, labelPaint)
        c.drawText("B (90°)", 120f, 595f, labelPaint)
        c.drawText("C", 595f, 575f, labelPaint)
        c.drawText("a = 6 cm", 60f, 415f, labelPaint)
        c.drawText("b = 8 cm", 335f, 602f, labelPaint)
        c.drawText("c = ?", 400f, 385f, Paint(labelPaint).apply { color = Color.parseColor("#DC2626") })

        // Right column instructions
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 28f
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("المعطيات:", 1180f, 200f, headerPaint.apply { textSize = 32f })
        c.drawText("مثلث ABC قائم الزاوية في B", 1180f, 255f, bodyPaint)
        c.drawText("AB = 6 cm  و  BC = 8 cm", 1180f, 305f, bodyPaint)
        c.drawText("المطلوب:", 1180f, 385f, headerPaint)
        c.drawText("1. احسب طول الوتر AC باستخدام: c² = a² + b²", 1180f, 440f, bodyPaint)
        c.drawText("2. قس الزاوية C باستخدام أداة المنقلة التفاعلية!", 1180f, 495f, bodyPaint)
        c.drawText("3. ارسم الدائرة المحيطة بالمثلث بأداة الفرجار.", 1180f, 550f, bodyPaint)

        val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B7A4B")
            textSize = 24f
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("جرّب الآن: افتح (أدوات الشرح والرياضيات) بالأعلى لاستخدام المسطرة والمنقلة فوق هذه الصفحة.", 1180f, 650f, tipPaint)
        pdf.finishPage(page)
    }

    private fun drawPage3AlgebraGraph(pdf: PdfDocument) {
        val pageInfo = PdfDocument.PageInfo.Builder(1280, 720, 3).create()
        val page = pdf.startPage(pageInfo)
        val c = page.canvas
        c.drawColor(Color.WHITE)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("الجبر والدوال: التمثيل البياني للدوال", 1200f, 84f, titlePaint)

        // Coordinate plane box on left
        val left = 100f
        val top = 140f
        val right = 660f
        val bottom = 640f
        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        val unit = 45f

        val gridPaint = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 2f }
        for (i in -6..6) {
            c.drawLine(cx + i * unit, top, cx + i * unit, bottom, gridPaint)
        }
        for (j in -5..5) {
            c.drawLine(left, cy + j * unit, right, cy + j * unit, gridPaint)
        }
        val axisPaint = Paint().apply { color = Color.parseColor("#0F172A"); strokeWidth = 4f }
        c.drawLine(left, cy, right, cy, axisPaint)
        c.drawLine(cx, top, cx, bottom, axisPaint)

        // Plot f(x) = 0.5*x^2 - 2
        val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }
        val curve = Path()
        var started = false
        var x = -4.2
        while (x <= 4.2) {
            val y = 0.5 * x * x - 2.0
            val px = (cx + x * unit).toFloat()
            val py = (cy - y * unit).toFloat()
            if (py in top..bottom) {
                if (!started) {
                    curve.moveTo(px, py)
                    started = true
                } else {
                    curve.lineTo(px, py)
                }
            }
            x += 0.08
        }
        c.drawPath(curve, curvePaint)

        // Plot g(x) = sin(x)
        val sinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0E9F6E")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val sinPath = Path()
        var sStarted = false
        var sx = -6.0
        while (sx <= 6.0) {
            val sy = sin(sx) * 2.0
            val px = (cx + sx * unit).toFloat()
            val py = (cy - sy * unit).toFloat()
            if (!sStarted) {
                sinPath.moveTo(px, py)
                sStarted = true
            } else {
                sinPath.lineTo(px, py)
            }
            sx += 0.1
        }
        c.drawPath(sinPath, sinPaint)

        val eqPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 29f
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("أمثلة للدوال:", 1180f, 210f, titlePaint.apply { textSize = 32f })
        c.drawText("• f(x) = 0.5x² - 2   (الجذور: x = ±2)", 1180f, 275f, eqPaint)
        c.drawText("• g(x) = 2·sin(x)    (دالة دورية)", 1180f, 330f, eqPaint)
        c.drawText("• h(x) = x² - 4x + 3  (جرّب رسمها الآن!)", 1180f, 385f, eqPaint)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EFF6FF") }
        c.drawRoundRect(RectF(720f, 440f, 1185f, 610f), 18f, 18f, cardPaint)
        c.drawText("استخدم راسم الدوال البيانية من الشريط", 1160f, 500f, Paint(eqPaint).apply {
            color = Color.parseColor("#1D4ED8")
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        c.drawText("اضغط (تثبيت على الصفحة) لإضافة أي", 1160f, 545f, eqPaint)
        c.drawText("رسم بياني مباشرة فوق ملف PDF.", 1160f, 585f, eqPaint)

        pdf.finishPage(page)
    }

    private fun drawPage4ProjectorGuide(pdf: PdfDocument) {
        val pageInfo = PdfDocument.PageInfo.Builder(1280, 720, 4).create()
        val page = pdf.startPage(pageInfo)
        val c = page.canvas
        c.drawColor(Color.parseColor("#0B0E14"))

        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            textSize = 42f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("دليل التشغيل السريع للبروجكتور HY300A", 1190f, 105f, title)

        val steps = listOf(
            "1) نقطة الاتصال بدون واي فاي: شغّل Hotspot من باقة هاتفك واربط البروجكتور بها.",
            "2) البوابة المدمجة (Port 8080): امسح QR من أي هاتف لإرسال PDF أو التحكم بالليزر.",
            "3) فلاشة USB التلقائية: أدخل الفلاشة (FAT32) ليظهر تنبيه فوري بفتح الملفات.",
            "4) فلاتر السطوع: استخدم فلتر (تباين عالي) لوضوح ممتاز مع 120-150 ANSI Lumens."
        )
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textSize = 27f
            textAlign = Paint.Align.RIGHT
        }
        steps.forEachIndexed { idx, s ->
            val y = 200f + idx * 105f
            c.drawRoundRect(
                RectF(90f, y - 48f, 1190f, y + 32f),
                16f,
                16f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#151A24") }
            )
            c.drawText(s, 1165f, y, body)
        }

        // Subtle decorative geometric rings
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        for (i in 0 until 6) {
            val angle = i * Math.PI / 3.0
            c.drawCircle((150 + 25 * cos(angle)).toFloat(), (650 + 25 * sin(angle)).toFloat(), 16f, ring)
        }

        pdf.finishPage(page)
    }

    /**
     * Generates a 2nd built-in 3-page Geometry & Algebra workbook PDF so Home looks balanced
     * before storage permission is granted and teachers can test Merge/Split PDF immediately.
     */
    fun ensureSecondSamplePdf(context: Context): File {
        val docsDir = File(context.filesDir, "samples").apply { mkdirs() }
        val file = File(docsDir, "ElgazzarPDF_Math_Sample.pdf")
        if (file.exists() && file.length() > 4096) return file

        val pdf = PdfDocument()
        try {
            drawMathSamplePage1Cover(pdf)
            drawMathSamplePage2Quadratic(pdf)
            drawMathSamplePage3GraphPaper(pdf)

            FileOutputStream(file).use { out ->
                pdf.writeTo(out)
            }
        } finally {
            pdf.close()
        }
        return file
    }

    private fun drawMathSamplePage1Cover(pdf: PdfDocument) {
        val pageInfo = PdfDocument.PageInfo.Builder(1280, 720, 1).create()
        val page = pdf.startPage(pageInfo)
        val c = page.canvas
        c.drawColor(Color.parseColor("#0B1120"))

        c.drawRoundRect(
            RectF(64f, 64f, 1216f, 656f),
            28f,
            28f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#131C2E") }
        )
        c.drawRoundRect(
            RectF(64f, 64f, 1216f, 80f),
            8f,
            8f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#10B981") }
        )

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2563EB") }
        c.drawRoundRect(RectF(870f, 124f, 1150f, 176f), 24f, 24f, badgePaint)
        c.drawText(
            "ملخص رياضيات تفاعلي",
            1010f,
            159f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 23f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
        )

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textSize = 50f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("نماذج هندسة وجبر — تدريبات الصف", 1150f, 268f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 28f
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("جاهز للشرح المباشر واختبار دمج وتقسيم ملفات PDF في Elgazzar PDF", 1150f, 330f, subPaint)

        // Geometric showcase on left
        val shapeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }
        val shapeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            alpha = 60
            style = Paint.Style.FILL
        }
        c.drawCircle(240f, 470f, 100f, shapeFill)
        c.drawCircle(240f, 470f, 100f, shapeStroke)
        val hex = Path()
        for (i in 0 until 6) {
            val a = i * Math.PI / 3.0 - Math.PI / 6.0
            val px = (240 + 78 * cos(a)).toFloat()
            val py = (470 + 78 * sin(a)).toFloat()
            if (i == 0) hex.moveTo(px, py) else hex.lineTo(px, py)
        }
        hex.close()
        c.drawPath(hex, Paint(shapeStroke).apply { color = Color.parseColor("#10B981"); strokeWidth = 4f })

        val cardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B") }
        val formulas = listOf(
            "مساحة المثلث = ½ × القاعدة × الارتفاع",
            "مساحة الدائرة = π × نق²   |   المحيط = 2 × π × نق",
            "المعادلة التربيعية: ax² + bx + c = 0"
        )
        formulas.forEachIndexed { idx, text ->
            val top = 390f + idx * 72f
            c.drawRoundRect(RectF(410f, top, 1150f, top + 56f), 14f, 14f, cardBg)
            c.drawText(
                text,
                1125f,
                top + 37f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#E2E8F0")
                    textSize = 25f
                    textAlign = Paint.Align.RIGHT
                }
            )
        }

        c.drawText(
            "Elgazzar PDF • 1 / 3",
            100f,
            625f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#64748B")
                textSize = 22f
                textAlign = Paint.Align.LEFT
            }
        )
        pdf.finishPage(page)
    }

    private fun drawMathSamplePage2Quadratic(pdf: PdfDocument) {
        val pageInfo = PdfDocument.PageInfo.Builder(1280, 720, 2).create()
        val page = pdf.startPage(pageInfo)
        val c = page.canvas
        c.drawColor(Color.WHITE)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("تمرين الجبر: حل المعادلة التربيعية بالقانون العام", 1190f, 88f, headerPaint)
        c.drawLine(80f, 114f, 1190f, 114f, Paint().apply { color = Color.parseColor("#10B981"); strokeWidth = 5f })

        val boxBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1F5F9") }
        c.drawRoundRect(RectF(100f, 150f, 1190f, 250f), 18f, 18f, boxBg)
        c.drawText(
            "أوجد مجموعة الحل في ح للمعادلة:   x² - 5x + 6 = 0",
            1155f,
            212f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1D4ED8")
                textSize = 32f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.RIGHT
            }
        )

        val stepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 28f
            textAlign = Paint.Align.RIGHT
        }
        val steps = listOf(
            "1) المعاملات:  a = 1  ،  b = -5  ،  c = 6",
            "2) المميّز:  Δ = b² - 4ac = (-5)² - 4(1)(6) = 25 - 24 = 1 > 0",
            "3) التحليل المباشر:  (x - 2)(x - 3) = 0",
            "4) إذن جذرا المعادلة هما:  x₁ = 2   ،   x₂ = 3"
        )
        steps.forEachIndexed { idx, line ->
            c.drawText(line, 1165f, 325f + idx * 68f, stepPaint)
        }

        // Practice space box
        val dashedBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        c.drawRoundRect(RectF(100f, 575f, 1190f, 665f), 16f, 16f, dashedBorder)
        c.drawText(
            "مساحة شرح المعلم (استخدم القلم أو الليزر أعلى الصفحة لحل: x² - 7x + 12 = 0)",
            1165f,
            630f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#475569")
                textSize = 24f
                textAlign = Paint.Align.RIGHT
            }
        )

        c.drawText(
            "Elgazzar PDF • 2 / 3",
            100f,
            700f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#64748B")
                textSize = 20f
                textAlign = Paint.Align.LEFT
            }
        )
        pdf.finishPage(page)
    }

    private fun drawMathSamplePage3GraphPaper(pdf: PdfDocument) {
        val pageInfo = PdfDocument.PageInfo.Builder(1280, 720, 3).create()
        val page = pdf.startPage(pageInfo)
        val c = page.canvas
        c.drawColor(Color.WHITE)

        val left = 80f
        val top = 96f
        val right = 1200f
        val bottom = 656f
        val step = 40f

        val minorGrid = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 1.5f }
        var x = left
        while (x <= right) {
            c.drawLine(x, top, x, bottom, minorGrid)
            x += step
        }
        var y = top
        while (y <= bottom) {
            c.drawLine(left, y, right, y, minorGrid)
            y += step
        }

        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        val axisPaint = Paint().apply { color = Color.parseColor("#0F172A"); strokeWidth = 4f }
        c.drawLine(left, cy, right, cy, axisPaint)
        c.drawLine(cx, top, cx, bottom, axisPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("ورقة رسم بياني جاهزة للعرض — المستوى الإحداثي (X , Y)", 1200f, 64f, titlePaint)

        val axisLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        c.drawText("X", right - 26f, cy - 12f, axisLabel)
        c.drawText("Y", cx + 14f, top + 28f, axisLabel)
        c.drawText(
            "Elgazzar PDF • 3 / 3",
            80f,
            695f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#64748B")
                textSize = 20f
                textAlign = Paint.Align.LEFT
            }
        )
        pdf.finishPage(page)
    }
}
