package com.example.cekdelai

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import androidx.camera.core.ImageProxy
import java.io.ByteArrayOutputStream

object YuvToRgbConverter {

    fun convert(image: ImageProxy): Bitmap {

        require(image.format == ImageFormat.YUV_420_888) {
            "Format kamera bukan YUV_420_888"
        }

        val width = image.width
        val height = image.height

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val nv21 = ByteArray(width * height * 3 / 2)

        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer

        var index = 0

        for (row in 0 until height) {
            for (col in 0 until width) {
                nv21[index++] = yBuffer.get(
                    row * yPlane.rowStride + col * yPlane.pixelStride
                )
            }
        }

        val chromaHeight = height / 2
        val chromaWidth = width / 2

        for (row in 0 until chromaHeight) {
            for (col in 0 until chromaWidth) {

                val uIndex =
                    row * uPlane.rowStride + col * uPlane.pixelStride

                val vIndex =
                    row * vPlane.rowStride + col * vPlane.pixelStride

                nv21[index++] = vBuffer.get(vIndex)
                nv21[index++] = uBuffer.get(uIndex)
            }
        }

        val yuvImage = YuvImage(
            nv21,
            ImageFormat.NV21,
            width,
            height,
            null
        )

        val output = ByteArrayOutputStream()

        yuvImage.compressToJpeg(
            Rect(0, 0, width, height),
            95,
            output
        )

        val bitmap = android.graphics.BitmapFactory.decodeByteArray(
            output.toByteArray(),
            0,
            output.size()
        ) ?: throw IllegalStateException("Gagal mengubah frame kamera")

        return if (image.imageInfo.rotationDegrees != 0) {
            val matrix = android.graphics.Matrix().apply {
                postRotate(image.imageInfo.rotationDegrees.toFloat())
            }

            Bitmap.createBitmap(
                bitmap,
                0,
                0,
                bitmap.width,
                bitmap.height,
                matrix,
                true
            ).also {
                bitmap.recycle()
            }
        } else {
            bitmap
        }
    }
}
