package com.disaster.classifier

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import kotlin.math.exp
import kotlin.math.max

class OnnxClassifier(context: Context) {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    companion object {
        const val NUM_LABELS = 5
        const val EMB_DIM = 768
        const val TEMPERATURE = 1.5f

        val LABEL_KO = arrayOf("긴급 아님", "낮은 긴급성", "중간 긴급성", "높은 긴급성", "매우 높은 긴급성")
        val LABEL_EN = arrayOf("Non-Emergency", "Low Urgency", "Moderate Urgency", "High Urgency", "Critical")
        val PRIORITY_KO = arrayOf("일반", "일반", "주의", "주의", "긴급")
        val PRIORITY_EN = arrayOf("Normal", "Normal", "Caution", "Caution", "Urgent")
    }

    data class OnnxResult(val logits: FloatArray, val embedding: FloatArray)

    init {
        android.util.Log.d("OnnxClassifier", "OnnxClassifier 초기화 시작")
        val bytes = context.assets.open("koelectra_v22_fp16.onnx").use { it.readBytes() }
        session = env.createSession(bytes)
    }

    fun run(inputIds: LongArray, attentionMask: LongArray, tokenTypeIds: LongArray): OnnxResult {
        val ids2d   = Array(1) { inputIds }
        val mask2d  = Array(1) { attentionMask }
        val type2d  = Array(1) { tokenTypeIds }

        val tIds  = OnnxTensor.createTensor(env, ids2d)
        val tMask = OnnxTensor.createTensor(env, mask2d)
        val tType = OnnxTensor.createTensor(env, type2d)

        val inputs = mapOf(
            "input_ids"      to tIds,
            "attention_mask" to tMask,
            "token_type_ids" to tType
        )

        val out = session.run(inputs)

        // float16이든 float32든 FloatArray로 변환
        fun toFloatArray(tensor: ai.onnxruntime.OnnxTensor): FloatArray {
            val buf = tensor.floatBuffer  // ONNX Runtime이 float16 → float32 자동 변환
            val arr = FloatArray(buf.remaining())
            buf.get(arr)
            return arr
        }

        val logitsTensor    = out["logits"]!!.get() as ai.onnxruntime.OnnxTensor
        val embeddingTensor = out["cls_embedding"]!!.get() as ai.onnxruntime.OnnxTensor

        val logits    = toFloatArray(logitsTensor)
        val embedding = toFloatArray(embeddingTensor)

        tIds.close(); tMask.close(); tType.close(); out.close()
        return OnnxResult(logits, embedding)
    }

    fun softmaxWithTemp(logits: FloatArray, temp: Float = TEMPERATURE): FloatArray {
        val maxVal = logits.max()!!
        val exp = FloatArray(logits.size) { exp((logits[it] / temp - maxVal / temp).toDouble()).toFloat() }
        val sum = exp.sum()
        return FloatArray(exp.size) { exp[it] / sum }
    }

    fun close() {
        session.close()
    }
}
