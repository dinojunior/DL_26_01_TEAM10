package com.disaster.classifier

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Combines BertTokenizer + OnnxClassifier + KnnOod into a single classify call.
 *
 * stage == "ondevice"  → confident in-distribution result, no server needed
 * stage == "needs_llm" → OOD or low confidence, caller should fall back to server
 */
class OnDeviceClassifier(context: Context) {

    private val tokenizer = BertTokenizer(context)
    private val onnx      = OnnxClassifier(context)
    private val knn       = KnnOod(context)

    companion object {
        const val CONF_THR = 0.70f

        private val LABEL_KO = OnnxClassifier.LABEL_KO
        private val LABEL_EN = OnnxClassifier.LABEL_EN
        private val PRIORITY_KO = OnnxClassifier.PRIORITY_KO
        private val PRIORITY_EN = OnnxClassifier.PRIORITY_EN
    }

    data class Result(
        val label: String,
        val priority: String,
        val confidence: Float,
        val ood: Boolean,
        val knnScore: Float,
        /** "ondevice" = use this result directly; "needs_llm" = caller must call server */
        val stage: String
    )

    /** CPU-bound work runs on Dispatchers.Default. */
    suspend fun classify(text: String, lang: String): Result = withContext(Dispatchers.Default) {
        val (inputIds, attentionMask, tokenTypeIds) = tokenizer.encode(text)
        val onnxResult = onnx.run(inputIds, attentionMask, tokenTypeIds)
        val probs      = onnx.softmaxWithTemp(onnxResult.logits)

        val predIdx    = probs.indices.maxByOrNull { probs[it] } ?: 0
        val confidence = probs[predIdx]

        val knnScore = knn.knnScore(onnxResult.embedding)
        val isOod    = knnScore > KnnOod.OOD_THRESHOLD

        val label    = if (lang == "en") LABEL_EN[predIdx]    else LABEL_KO[predIdx]
        val priority = if (lang == "en") PRIORITY_EN[predIdx] else PRIORITY_KO[predIdx]

        val stage = if (!isOod && confidence >= CONF_THR) "ondevice" else "needs_llm"

        Result(
            label      = label,
            priority   = priority,
            confidence = confidence,
            ood        = isOod,
            knnScore   = knnScore,
            stage      = stage
        )
    }

    fun close() {
        onnx.close()
        knn.close()
    }
}
