package com.disaster.classifier

import android.content.Context
import android.content.res.AssetFileDescriptor
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.sqrt

class KnnOod(context: Context) {

    private val embsBuf: java.nio.ShortBuffer   // memory-mapped float16 embeddings
    private val labels: IntArray

    // Hold references to prevent GC closing the underlying file
    @Suppress("unused") private val embsFd: AssetFileDescriptor
    @Suppress("unused") private val embsFis: FileInputStream

    companion object {
        const val KNN_N = 95890
        const val KNN_D = 768
        const val K = 20
        const val OOD_THRESHOLD = 0.005f

        // Lazy lookup table for float16 → float32 (65536 entries, ~256 KB)
        private val F16_TABLE: FloatArray by lazy {
            FloatArray(65536) { bits ->
                val exp  = (bits shr 10) and 0x1F
                val mant =  bits and 0x3FF
                val sign =  bits ushr 15
                val absVal = when (exp) {
                    0  -> mant * (1f / (1 shl 24))
                    31 -> if (mant == 0) Float.POSITIVE_INFINITY else Float.NaN
                    else -> java.lang.Float.intBitsToFloat(((exp + 112) shl 23) or (mant shl 13))
                }
                if (sign != 0) -absVal else absVal
            }
        }

        private fun f16(h: Short): Float = F16_TABLE[h.toInt() and 0xFFFF]
    }

    init {
        android.util.Log.d("KnnOod", "KnnOod 초기화 시작")
        // Warm up the lookup table on the init thread (avoids first-query latency)
        @Suppress("UNUSED_EXPRESSION") F16_TABLE

        // Load labels (~375 KB) into IntArray
        val labelBytes = context.assets.open("knn_labels_i32.bin").use { it.readBytes() }
        val labelBuf = ByteBuffer.wrap(labelBytes).order(ByteOrder.LITTLE_ENDIAN)
        labels = IntArray(KNN_N) { labelBuf.getInt() }

        // Memory-map the 140 MB embedding file (stays outside Java heap)
        embsFd  = context.assets.openFd("knn_embs_f16.bin")
        embsFis = FileInputStream(embsFd.fileDescriptor)
        val mapped = embsFis.channel.map(
            FileChannel.MapMode.READ_ONLY,
            embsFd.startOffset,
            embsFd.declaredLength
        ).order(ByteOrder.LITTLE_ENDIAN)
        embsBuf = mapped.asShortBuffer()
    }

    /**
     * Returns mean cosine distance to K nearest neighbours.
     * Lower = more in-distribution. OOD if result > OOD_THRESHOLD.
     */
    fun knnScore(rawQuery: FloatArray): Float {
        // L2-normalise query
        var qNorm = 0f
        for (v in rawQuery) qNorm += v * v
        qNorm = sqrt(qNorm.toDouble()).toFloat()
        val q = if (qNorm > 1e-8f) FloatArray(KNN_D) { rawQuery[it] / qNorm } else rawQuery

        // Reusable buffers (one per call, ~3 KB – negligible)
        val rowBuf  = ShortArray(KNN_D)
        val tmpRow  = FloatArray(KNN_D)

        // Top-K minimum distances (max-value sentinels until filled)
        val kDists  = FloatArray(K) { Float.MAX_VALUE }
        var worstDist = Float.MAX_VALUE
        var worstIdx  = 0

        // Duplicate buffer to keep position independent (thread-safe-ish)
        val buf = embsBuf.duplicate().also { it.rewind() }

        for (i in 0 until KNN_N) {
            // Bulk-read one row
            buf.get(rowBuf, 0, KNN_D)

            // Convert float16 → float32 and accumulate row norm
            var rowNorm = 0f
            for (d in 0 until KNN_D) {
                val f = f16(rowBuf[d])
                tmpRow[d] = f
                rowNorm += f * f
            }
            if (rowNorm < 1e-12f) continue
            val invNorm = 1f / sqrt(rowNorm.toDouble()).toFloat()

            // Dot product with normalised row → cosine similarity
            var dot = 0f
            for (d in 0 until KNN_D) dot += q[d] * tmpRow[d] * invNorm

            val dist = 1f - dot
            if (dist < worstDist) {
                kDists[worstIdx] = dist
                // Find new worst (max) in kDists
                worstDist = -Float.MAX_VALUE
                for (k in 0 until K) {
                    if (kDists[k] > worstDist) { worstDist = kDists[k]; worstIdx = k }
                }
            }
        }

        val valid = kDists.filter { it < Float.MAX_VALUE }
        return if (valid.isEmpty()) 0f else valid.average().toFloat()
    }

    fun isOod(embedding: FloatArray): Boolean = knnScore(embedding) > OOD_THRESHOLD

    fun close() {
        runCatching { embsFis.close() }
        runCatching { embsFd.close() }
    }
}
