package com.tory.pms.parser

/**
 * Pluggable on-device ML interface implemented by :core-ai (and future ONNX/LiteRT upgrades).
 * Keeps :core-parser free of model-format or Android dependencies.
 */
data class AiPrediction(
    val label: String,
    val confidence: Float
)

data class AiAnalysis(
    val isPromoProb: Float,
    val expiryIntent: AiPrediction,
    val category: AiPrediction
)

interface OnDeviceAiModel {
    val modelVersion: String
    fun analyze(text: String): AiAnalysis
}
