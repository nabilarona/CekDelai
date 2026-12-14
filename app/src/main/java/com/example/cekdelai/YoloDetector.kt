package com.example.cekdelai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

class YoloDetector(context: Context) {

    companion object {
        private const val TAG = "YOLO_DEBUG"

        private const val INPUT_SIZE = 640
        private const val NUM_PREDICTIONS = 8400

        private const val CONF_THRESHOLD = 0.25f
        private const val IOU_THRESHOLD = 0.45f

        private const val NUM_CLASSES = 2

        private const val PAD_VALUE = 114
    }

    private val interpreter: Interpreter

    init {

        val modelBuffer = context.assets.open("best.tflite").use {
            val bytes = it.readBytes()

            ByteBuffer.allocateDirect(bytes.size)
                .order(ByteOrder.nativeOrder())
                .apply {
                    put(bytes)
                    rewind()
                }
        }

        interpreter = Interpreter(
            modelBuffer,
            Interpreter.Options().apply {
                setNumThreads(4)
            }
        )

        val inputTensor = interpreter.getInputTensor(0)
        val outputTensor = interpreter.getOutputTensor(0)

        val inputShape = inputTensor.shape()
        val outputShape = outputTensor.shape()

        Log.d(TAG, "INPUT SHAPE: ${inputShape.contentToString()}")
        Log.d(TAG, "OUTPUT SHAPE: ${outputShape.contentToString()}")

        require(
            inputShape.contentEquals(intArrayOf(1, 3, 640, 640))
        ) {
            "Input model tidak sesuai: ${inputShape.contentToString()}"
        }

        require(
            outputShape.contentEquals(intArrayOf(1, 6, 8400))
        ) {
            "Output model tidak sesuai: ${outputShape.contentToString()}"
        }

        require(inputTensor.dataType() == DataType.FLOAT32) {
            "Input model harus FLOAT32"
        }

        require(outputTensor.dataType() == DataType.FLOAT32) {
            "Output model harus FLOAT32"
        }

        Log.d(TAG, "Model berhasil dimuat")
    }

    @Synchronized
    fun detect(bitmap: Bitmap): List<DetectionResult> {

        if (bitmap.isRecycled) {
            Log.e(TAG, "Bitmap sudah direcycle")
            return emptyList()
        }

        val originalWidth = bitmap.width
        val originalHeight = bitmap.height

        if (originalWidth <= 0 || originalHeight <= 0) {
            return emptyList()
        }

        var resizedBitmap: Bitmap? = null
        var inputBitmap: Bitmap? = null

        try {

            // =========================================
            // 1. LETTERBOX
            // =========================================

            val scale = min(
                INPUT_SIZE.toFloat() / originalWidth,
                INPUT_SIZE.toFloat() / originalHeight
            )

            val resizedWidth = (originalWidth * scale)
                .toInt()
                .coerceIn(1, INPUT_SIZE)

            val resizedHeight = (originalHeight * scale)
                .toInt()
                .coerceIn(1, INPUT_SIZE)

            // Gunakan padding integer agar posisi gambar
            // sama persis dengan posisi pada bitmap input.

            val padLeft = (INPUT_SIZE - resizedWidth) / 2
            val padTop = (INPUT_SIZE - resizedHeight) / 2

            // Gunakan skala aktual setelah pembulatan ukuran resize.
            // Skala X dan Y bisa sedikit berbeda.

            val scaleX = resizedWidth.toFloat() / originalWidth
            val scaleY = resizedHeight.toFloat() / originalHeight

            Log.d(TAG, "===== PREPROCESSING =====")
            Log.d(TAG, "ORIGINAL: ${originalWidth}x${originalHeight}")
            Log.d(TAG, "SCALE: $scale")
            Log.d(TAG, "RESIZED: ${resizedWidth}x${resizedHeight}")
            Log.d(TAG, "PAD X: $padLeft")
            Log.d(TAG, "PAD Y: $padTop")

            resizedBitmap = Bitmap.createScaledBitmap(
                bitmap,
                resizedWidth,
                resizedHeight,
                true
            )

            inputBitmap = Bitmap.createBitmap(
                INPUT_SIZE,
                INPUT_SIZE,
                Bitmap.Config.ARGB_8888
            )

            val canvas = Canvas(inputBitmap!!)

            canvas.drawColor(
                Color.rgb(PAD_VALUE, PAD_VALUE, PAD_VALUE)
            )

            canvas.drawBitmap(
                resizedBitmap!!,
                padLeft.toFloat(),
                padTop.toFloat(),
                Paint(Paint.FILTER_BITMAP_FLAG)
            )

            // =========================================
            // 2. PREPROCESSING RGB NCHW
            // =========================================

            val input = ByteBuffer.allocateDirect(
                3 * INPUT_SIZE * INPUT_SIZE * 4
            ).order(ByteOrder.nativeOrder())

            val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)

            inputBitmap!!.getPixels(
                pixels,
                0,
                INPUT_SIZE,
                0,
                0,
                INPUT_SIZE,
                INPUT_SIZE
            )

            // Format input:
            // [1, 3, 640, 640]
            // Channel 0 = Red
            // Channel 1 = Green
            // Channel 2 = Blue

            for (channel in 0 until 3) {

                for (pixel in pixels) {

                    val value = when (channel) {
                        0 -> Color.red(pixel)
                        1 -> Color.green(pixel)
                        else -> Color.blue(pixel)
                    }

                    input.putFloat(value / 255f)
                }
            }

            input.rewind()

            // =========================================
            // 3. INFERENCE
            // =========================================

            val output = Array(1) {
                Array(6) {
                    FloatArray(NUM_PREDICTIONS)
                }
            }

            interpreter.run(input, output)

            // =========================================
            // 4. DETEKSI FORMAT KOORDINAT
            // =========================================

            // Output YOLO dapat berupa koordinat piksel
            // atau koordinat ternormalisasi.
            //
            // Periksa seluruh output koordinat, bukan hanya
            // beberapa prediksi pertama.

            var maxCoordinateValue = 0f

            for (row in 0 until 4) {
                for (i in 0 until NUM_PREDICTIONS) {

                    val value = output[0][row][i]

                    if (value.isFinite()) {
                        maxCoordinateValue = max(
                            maxCoordinateValue,
                            kotlin.math.abs(value)
                        )
                    }
                }
            }

            val normalizedCoordinates =
                maxCoordinateValue <= 2f

            val coordinateMultiplier =
                if (normalizedCoordinates) {
                    INPUT_SIZE.toFloat()
                } else {
                    1f
                }

            Log.d(
                TAG,
                "COORDINATE FORMAT: ${
                    if (normalizedCoordinates) "NORMALIZED" else "PIXEL"
                }"
            )

            Log.d(
                TAG,
                "MAX RAW COORDINATE: $maxCoordinateValue"
            )

            // =========================================
            // 5. DECODE OUTPUT
            // =========================================

            val predictions = mutableListOf<DetectionResult>()

            var candidates = 0
            var invalidBoxes = 0

            for (i in 0 until NUM_PREDICTIONS) {

                val damagedScore = output[0][4][i]
                val healthyScore = output[0][5][i]

                if (
                    !damagedScore.isFinite() ||
                    !healthyScore.isFinite()
                ) {
                    continue
                }

                val labelId: Int
                val confidence: Float

                if (damagedScore >= healthyScore) {
                    labelId = 0
                    confidence = damagedScore
                } else {
                    labelId = 1
                    confidence = healthyScore
                }

                if (
                    confidence < CONF_THRESHOLD ||
                    confidence > 1f
                ) {
                    continue
                }

                candidates++

                // Koordinat output model.

                val cx = output[0][0][i] * coordinateMultiplier
                val cy = output[0][1][i] * coordinateMultiplier

                val boxWidth =
                    output[0][2][i] * coordinateMultiplier

                val boxHeight =
                    output[0][3][i] * coordinateMultiplier

                if (
                    !cx.isFinite() ||
                    !cy.isFinite() ||
                    !boxWidth.isFinite() ||
                    !boxHeight.isFinite() ||
                    boxWidth <= 0f ||
                    boxHeight <= 0f
                ) {
                    invalidBoxes++
                    continue
                }

                // =====================================
                // 6. KONVERSI XYWH KE XYXY
                // =====================================

                val x1 = cx - boxWidth / 2f
                val y1 = cy - boxHeight / 2f

                val x2 = cx + boxWidth / 2f
                val y2 = cy + boxHeight / 2f

                if (
                    !x1.isFinite() ||
                    !y1.isFinite() ||
                    !x2.isFinite() ||
                    !y2.isFinite() ||
                    x2 <= x1 ||
                    y2 <= y1
                ) {
                    invalidBoxes++
                    continue
                }

                // =====================================
                // 7. BATAS AREA GAMBAR LETTERBOX
                // =====================================

                val contentLeft = padLeft.toFloat()
                val contentTop = padTop.toFloat()

                val contentRight =
                    (padLeft + resizedWidth).toFloat()

                val contentBottom =
                    (padTop + resizedHeight).toFloat()

                // Tolak box yang sepenuhnya berada di padding.

                if (
                    x2 <= contentLeft ||
                    y2 <= contentTop ||
                    x1 >= contentRight ||
                    y1 >= contentBottom
                ) {
                    invalidBoxes++
                    continue
                }

                // Clip box ke area gambar asli pada input 640.

                val clippedX1 = max(x1, contentLeft)
                val clippedY1 = max(y1, contentTop)

                val clippedX2 = min(x2, contentRight)
                val clippedY2 = min(y2, contentBottom)

                if (
                    clippedX2 <= clippedX1 ||
                    clippedY2 <= clippedY1
                ) {
                    invalidBoxes++
                    continue
                }

                // =====================================
                // 8. KEMBALIKAN KE KOORDINAT ASLI
                // =====================================

                val left =
                    (clippedX1 - padLeft) / scaleX

                val top =
                    (clippedY1 - padTop) / scaleY

                val right =
                    (clippedX2 - padLeft) / scaleX

                val bottom =
                    (clippedY2 - padTop) / scaleY

                val finalLeft =
                    left.coerceIn(0f, originalWidth.toFloat())

                val finalTop =
                    top.coerceIn(0f, originalHeight.toFloat())

                val finalRight =
                    right.coerceIn(0f, originalWidth.toFloat())

                val finalBottom =
                    bottom.coerceIn(0f, originalHeight.toFloat())

                if (
                    finalRight <= finalLeft ||
                    finalBottom <= finalTop
                ) {
                    invalidBoxes++
                    continue
                }

                predictions.add(
                    DetectionResult(
                        left = finalLeft,
                        top = finalTop,
                        right = finalRight,
                        bottom = finalBottom,
                        score = confidence,
                        labelId = labelId
                    )
                )
            }

            Log.d(TAG, "CANDIDATES: $candidates")
            Log.d(TAG, "INVALID BOXES: $invalidBoxes")
            Log.d(TAG, "VALID BOXES: ${predictions.size}")

            // =========================================
            // 9. NON MAXIMUM SUPPRESSION
            // =========================================

            val results = applyNms(predictions)

            Log.d(TAG, "===== FINAL RESULTS =====")
            Log.d(TAG, "FINAL DETECTIONS: ${results.size}")

            Log.d(
                TAG,
                "DAMAGED: ${results.count { it.labelId == 0 }}"
            )

            Log.d(
                TAG,
                "HEALTHY: ${results.count { it.labelId == 1 }}"
            )

            results.forEachIndexed { index, result ->

                Log.d(
                    TAG,
                    "OBJECT $index: ${result.label}, " +
                            "confidence=${result.score}, " +
                            "box=${result.left},${result.top}," +
                            "${result.right},${result.bottom}"
                )
            }

            return results

        } catch (e: Exception) {

            Log.e(TAG, "Detection error: ${e.message}", e)

            return emptyList()

        } finally {

            // Jangan recycle bitmap sumber.
            // Bitmap sumber masih mungkin digunakan MainActivity.

            inputBitmap?.let {
                if (!it.isRecycled) {
                    it.recycle()
                }
            }

            resizedBitmap?.let {
                if (
                    it !== bitmap &&
                    !it.isRecycled
                ) {
                    it.recycle()
                }
            }
        }
    }

    // =========================================
    // 10. NON MAXIMUM SUPPRESSION
    // =========================================

    private fun applyNms(
        detections: List<DetectionResult>
    ): List<DetectionResult> {

        val selected = mutableListOf<DetectionResult>()

        for (classId in 0 until NUM_CLASSES) {

            val candidates = detections
                .filter { it.labelId == classId }
                .sortedByDescending { it.score }
                .toMutableList()

            while (candidates.isNotEmpty()) {

                val best = candidates.removeAt(0)

                selected.add(best)

                val iterator = candidates.iterator()

                while (iterator.hasNext()) {

                    val candidate = iterator.next()

                    val iou = calculateIoU(
                        best,
                        candidate
                    )

                    if (iou > IOU_THRESHOLD) {
                        iterator.remove()
                    }
                }
            }
        }

        return selected.sortedByDescending { it.score }
    }

    // =========================================
    // 11. CALCULATE IoU
    // =========================================

    private fun calculateIoU(
        a: DetectionResult,
        b: DetectionResult
    ): Float {

        val x1 = max(a.left, b.left)
        val y1 = max(a.top, b.top)

        val x2 = min(a.right, b.right)
        val y2 = min(a.bottom, b.bottom)

        val intersection = max(0f, x2 - x1) *
                max(0f, y2 - y1)

        val areaA =
            (a.right - a.left) *
                    (a.bottom - a.top)

        val areaB =
            (b.right - b.left) *
                    (b.bottom - b.top)

        val union = areaA + areaB - intersection

        return if (union > 0f) {
            intersection / union
        } else {
            0f
        }
    }

    // =========================================
    // 12. CLOSE INTERPRETER
    // =========================================

    fun close() {
        synchronized(this) {
            interpreter.close()
            Log.d(TAG, "Interpreter ditutup")
        }
    }
}
