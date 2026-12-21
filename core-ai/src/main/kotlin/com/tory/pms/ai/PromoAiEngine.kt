package com.tory.pms.ai

import com.tory.pms.parser.AiAnalysis
import com.tory.pms.parser.AiPrediction
import com.tory.pms.parser.OnDeviceAiModel
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp

/**
 * Pure-Kotlin INT8 quantized linear-softmax inference engine (~136 KB model, <0.5ms/SMS, zero native libs).
 * Loads the `PMSM` v1 binary produced by `ml/train_promo_ml.py`.
 */
class PromoAiEngine private constructor(
    private val featureDim: Int,
    private val tasks: Map<String, QuantizedTask>,
    override val modelVersion: String = "pmsm-v1-int8"
) : OnDeviceAiModel {

    private class QuantizedTask(
        val labels: Array<String>,
        val bias: FloatArray,
        val scales: FloatArray,
        val weightsInt8: ByteArray,
        val dim: Int
    ) {
        fun predict(idxs: IntArray, vals: FloatArray): Pair<AiPrediction, FloatArray> {
            val numC = labels.size
            val logits = FloatArray(numC)
            var maxLogit = Float.NEGATIVE_INFINITY
            for (c in 0 until numC) {
                var sum = 0f
                val rowOffset = c * dim
                for (i in idxs.indices) {
                    val wq = weightsInt8[rowOffset + idxs[i]].toInt()
                    sum += wq * vals[i]
                }
                val logit = sum * scales[c] + bias[c]
                logits[c] = logit
                if (logit > maxLogit) maxLogit = logit
            }
            val probs = FloatArray(numC)
            var expSum = 0f
            var bestIdx = 0
            for (c in 0 until numC) {
                val e = exp((logits[c] - maxLogit).toDouble()).toFloat()
                probs[c] = e
                expSum += e
            }
            for (c in 0 until numC) {
                probs[c] /= expSum
                if (probs[c] > probs[bestIdx]) bestIdx = c
            }
            return AiPrediction(labels[bestIdx], probs[bestIdx]) to probs
        }
    }

    override fun analyze(text: String): AiAnalysis {
        val (idxs, vals) = FeatureHasher.extract(text, featureDim)

        val promoTask = tasks["is_promo"]
        val promoProb = if (promoTask != null) {
            val (_, probs) = promoTask.predict(idxs, vals)
            val yesIdx = promoTask.labels.indexOf("PROMO")
            if (yesIdx >= 0) probs[yesIdx] else 0.5f
        } else 0.5f

        val expiryPred = tasks["expiry_intent"]?.predict(idxs, vals)?.first
            ?: AiPrediction("NO_EXPIRY", 0f)
        val catPred = tasks["category"]?.predict(idxs, vals)?.first
            ?: AiPrediction("GENERAL", 0f)

        return AiAnalysis(
            isPromoProb = promoProb,
            expiryIntent = expiryPred,
            category = catPred
        )
    }

    companion object {
        fun load(input: InputStream): PromoAiEngine {
            val bytes = input.readBytes()
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

            val magic = ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII)
            require(magic == "PMSM") { "Invalid model magic: $magic" }

            val version = buf.int
            require(version == 1) { "Unsupported model version: $version" }

            val dim = buf.int
            val taskCount = buf.int
            val tasks = LinkedHashMap<String, QuantizedTask>(taskCount)

            repeat(taskCount) {
                val nameLen = buf.short.toInt() and 0xFFFF
                val name = ByteArray(nameLen).also { buf.get(it) }.toString(Charsets.UTF_8)
                val numC = buf.int
                val labels = Array(numC) {
                    val lbLen = buf.short.toInt() and 0xFFFF
                    ByteArray(lbLen).also { buf.get(it) }.toString(Charsets.UTF_8)
                }
                val bias = FloatArray(numC) { buf.float }
                val scales = FloatArray(numC) { buf.float }
                val weights = ByteArray(numC * dim)
                buf.get(weights)
                tasks[name] = QuantizedTask(labels, bias, scales, weights, dim)
            }

            return PromoAiEngine(dim, tasks)
        }
    }
}
