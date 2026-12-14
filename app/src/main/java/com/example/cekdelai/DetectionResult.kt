package com.example.cekdelai

data class DetectionResult(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val score: Float,
    val labelId: Int
) {
    val label: String
        get() = when (labelId) {
            0 -> "Damaged"
            1 -> "Healthy"
            else -> "Unknown"
        }
}
