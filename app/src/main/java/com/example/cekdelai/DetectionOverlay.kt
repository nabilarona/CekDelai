package com.example.cekdelai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class DetectionOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 32f
        style = Paint.Style.FILL
        typeface = Typeface.DEFAULT_BOLD
    }

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var results: List<DetectionResult> = emptyList()
    private var sourceWidth = 1
    private var sourceHeight = 1
    private var fillCenter = false

    fun setResults(
        detections: List<DetectionResult>,
        width: Int,
        height: Int,
        useFillCenter: Boolean = false
    ) {
        results = detections.toList()
        sourceWidth = width.coerceAtLeast(1)
        sourceHeight = height.coerceAtLeast(1)
        fillCenter = useFillCenter
        invalidate()
    }

    fun clear() {
        results = emptyList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (results.isEmpty()) return

        val scaleX = width.toFloat() / sourceWidth
        val scaleY = height.toFloat() / sourceHeight

        val scale = if (fillCenter) {
            maxOf(scaleX, scaleY)
        } else {
            min(scaleX, scaleY)
        }

        val offsetX = (width - sourceWidth * scale) / 2f
        val offsetY = (height - sourceHeight * scale) / 2f

        results.forEach { result ->

            val color = if (result.labelId == 0) {
                Color.RED
            } else {
                Color.rgb(0, 200, 100)
            }

            boxPaint.color = color
            textPaint.color = Color.WHITE
            backgroundPaint.color = color

            val left = result.left * scale + offsetX
            val top = result.top * scale + offsetY
            val right = result.right * scale + offsetX
            val bottom = result.bottom * scale + offsetY

            canvas.drawRect(
                left,
                top,
                right,
                bottom,
                boxPaint
            )

            val label =
                "${result.label} ${(result.score * 100).toInt()}%"

            val textWidth = textPaint.measureText(label)
            val labelHeight = 40f
            val labelTop = (top - labelHeight).coerceAtLeast(0f)

            canvas.drawRect(
                left,
                labelTop,
                left + textWidth + 16f,
                labelTop + labelHeight,
                backgroundPaint
            )

            canvas.drawText(
                label,
                left + 8f,
                labelTop + 30f,
                textPaint
            )
        }
    }

    companion object {

        /**
         * Membuat salinan bitmap yang berisi:
         * 1. Foto asli.
         * 2. Bounding box.
         * 3. Label dan confidence.
         * 4. Jumlah total, sehat, dan rusak.
         * 5. Status analisis.
         */
        fun createAnnotatedBitmap(
            source: Bitmap,
            detections: List<DetectionResult>
        ): Bitmap {

            val output = source.copy(
                Bitmap.Config.ARGB_8888,
                true
            ) ?: throw IllegalStateException(
                "Gagal membuat bitmap hasil deteksi"
            )

            val canvas = Canvas(output)

            val minDimension = min(
                output.width,
                output.height
            ).toFloat()

            // =====================================
            // BOUNDING BOX
            // =====================================

            val stroke = (minDimension * 0.004f)
                .coerceAtLeast(3f)

            val labelTextSize = (minDimension * 0.035f)
                .coerceAtLeast(20f)

            val padding = (labelTextSize * 0.25f)
                .coerceAtLeast(6f)

            val labelHeight = labelTextSize + padding * 2f

            val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
            }

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                this.textSize = labelTextSize
                typeface = Typeface.DEFAULT_BOLD
                style = Paint.Style.FILL
            }

            val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
            }

            detections.forEach { result ->

                val color = if (result.labelId == 0) {
                    Color.RED
                } else {
                    Color.rgb(0, 200, 100)
                }

                boxPaint.color = color
                backgroundPaint.color = color

                val left = result.left.coerceIn(
                    0f,
                    output.width.toFloat()
                )

                val top = result.top.coerceIn(
                    0f,
                    output.height.toFloat()
                )

                val right = result.right.coerceIn(
                    0f,
                    output.width.toFloat()
                )

                val bottom = result.bottom.coerceIn(
                    0f,
                    output.height.toFloat()
                )

                if (right <= left || bottom <= top) {
                    return@forEach
                }

                canvas.drawRect(
                    left,
                    top,
                    right,
                    bottom,
                    boxPaint
                )

                val label =
                    "${result.label} ${(result.score * 100).toInt()}%"

                val textWidth = textPaint.measureText(label)

                val labelTop = (top - labelHeight)
                    .coerceAtLeast(0f)

                val labelRight = (left + textWidth + padding * 2)
                    .coerceAtMost(output.width.toFloat())

                canvas.drawRect(
                    left,
                    labelTop,
                    labelRight,
                    labelTop + labelHeight,
                    backgroundPaint
                )

                val baseline = labelTop +
                        (
                                labelHeight -
                                        textPaint.fontMetrics.ascent -
                                        textPaint.fontMetrics.descent
                                ) / 2f

                canvas.drawText(
                    label,
                    left + padding,
                    baseline,
                    textPaint
                )
            }

            // =====================================
            // PERHITUNGAN JUMLAH
            // =====================================

            val total = detections.size

            val damaged = detections.count {
                it.labelId == 0
            }

            val healthy = detections.count {
                it.labelId == 1
            }

            val status = when {
                total == 0 -> "Tidak ada objek terdeteksi"
                damaged > 0 -> "PERINGATAN: Kedelai rusak terdeteksi"
                else -> "Kondisi kedelai baik"
            }

            // =====================================
            // PANEL INFORMASI
            // =====================================

            val panelPadding = (minDimension * 0.035f)
                .coerceAtLeast(12f)

            val panelTextSize = (minDimension * 0.035f)
                .coerceAtLeast(20f)

            val titleTextSize = panelTextSize * 1.15f
            val lineSpacing = panelTextSize * 1.65f
            val statusTextSize = panelTextSize * 0.85f

            val panelHeight =
                panelPadding * 2 +
                        titleTextSize * 1.5f +
                        lineSpacing * 3 +
                        statusTextSize * 1.8f

            val panelLeft = panelPadding
            val panelTop = output.height - panelHeight - panelPadding
            val panelRight = output.width - panelPadding
            val panelBottom = output.height - panelPadding

            val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(25, 25, 25)
                alpha = 230
                style = Paint.Style.FILL
            }

            canvas.drawRoundRect(
                RectF(
                    panelLeft,
                    panelTop,
                    panelRight,
                    panelBottom
                ),
                panelPadding * 0.4f,
                panelPadding * 0.4f,
                panelPaint
            )

            val panelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = panelTextSize
                typeface = Typeface.DEFAULT_BOLD
            }

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = titleTextSize
                typeface = Typeface.DEFAULT_BOLD
            }

            val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (damaged > 0) {
                    Color.rgb(255, 100, 100)
                } else {
                    Color.rgb(100, 255, 150)
                }

                textSize = statusTextSize
                typeface = Typeface.DEFAULT_BOLD
            }

            val contentLeft = panelLeft + panelPadding
            var textY = panelTop + panelPadding

            // Judul
            textY += titleTextSize

            canvas.drawText(
                "HASIL DETEKSI CEKDELAI",
                contentLeft,
                textY,
                titlePaint
            )

            // Total
            textY += lineSpacing

            canvas.drawText(
                "Total: $total biji",
                contentLeft,
                textY,
                panelTextPaint
            )

            // Sehat
            textY += lineSpacing

            canvas.drawText(
                "Sehat: $healthy biji",
                contentLeft,
                textY,
                panelTextPaint
            )

            // Rusak
            textY += lineSpacing

            canvas.drawText(
                "Rusak: $damaged biji",
                contentLeft,
                textY,
                panelTextPaint
            )

            // Status
            textY += lineSpacing

            canvas.drawText(
                status,
                contentLeft,
                textY,
                statusPaint
            )

            return output
        }
    }
}
