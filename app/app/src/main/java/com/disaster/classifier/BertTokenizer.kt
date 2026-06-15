package com.disaster.classifier

import android.content.Context

class BertTokenizer(context: Context) {

    private val vocab: Map<String, Int>

    companion object {
        const val CLS_ID = 2
        const val SEP_ID = 3
        const val PAD_ID = 0
        const val UNK_ID = 1
        const val MAX_LEN = 96
    }

    init {
        android.util.Log.d("BertTokenizer", "BertTokenizer 초기화 시작")
        val map = HashMap<String, Int>(40000)
        context.assets.open("vocab.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEachIndexed { idx, line ->
                val token = line.trimEnd()
                if (token.isNotEmpty()) map[token] = idx
            }
        }
        vocab = map
    }

    // ── Unicode helpers ──────────────────────────────────────────────────────

    private fun isCjkChar(cp: Int): Boolean =
        (cp in 0x4E00..0x9FFF)   ||
        (cp in 0x3400..0x4DBF)   ||
        (cp in 0x20000..0x2A6DF) ||
        (cp in 0x2A700..0x2B73F) ||
        (cp in 0x2B740..0x2B81F) ||
        (cp in 0x2B820..0x2CEAF) ||
        (cp in 0xF900..0xFAFF)   ||
        (cp in 0x2F800..0x2FA1F)
    // Note: Hangul (0xAC00..0xD7A3) is intentionally excluded

    private fun isPunctuation(cp: Int): Boolean {
        // ASCII punctuation ranges
        if (cp in 33..47 || cp in 58..64 || cp in 91..96 || cp in 123..126) return true
        val type = Character.getType(cp)
        return type == Character.CONNECTOR_PUNCTUATION.toInt() ||
               type == Character.DASH_PUNCTUATION.toInt()      ||
               type == Character.START_PUNCTUATION.toInt()     ||
               type == Character.END_PUNCTUATION.toInt()       ||
               type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() ||
               type == Character.FINAL_QUOTE_PUNCTUATION.toInt()   ||
               type == Character.OTHER_PUNCTUATION.toInt()
    }

    // ── Pre-tokenization steps ───────────────────────────────────────────────

    /** Insert spaces around CJK Han characters (NOT Hangul). */
    private fun addCjkSpaces(text: String): String {
        val sb = StringBuilder(text.length * 2)
        for (ch in text) {
            val cp = ch.code
            if (isCjkChar(cp)) sb.append(' ').append(ch).append(' ')
            else sb.append(ch)
        }
        return sb.toString()
    }

    /** Split a word token on punctuation characters. */
    private fun splitOnPunct(word: String): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        for (ch in word) {
            if (isPunctuation(ch.code)) {
                if (cur.isNotEmpty()) { result += cur.toString(); cur.clear() }
                result += ch.toString()
            } else {
                cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) result += cur.toString()
        return result
    }

    // ── WordPiece ────────────────────────────────────────────────────────────

    private fun wordpieceIds(word: String): List<Int> {
        if (word.length > 200) return listOf(UNK_ID)

        // Whole-word lookup shortcut
        vocab[word]?.let { return listOf(it) }

        val ids = mutableListOf<Int>()
        var start = 0

        while (start < word.length) {
            var end = word.length
            var found = false
            while (start < end) {
                val sub = if (start == 0) word.substring(0, end)
                          else "##" + word.substring(start, end)
                val id = vocab[sub]
                if (id != null) {
                    ids += id
                    start = end
                    found = true
                    break
                }
                end--
            }
            if (!found) return listOf(UNK_ID)
        }
        return ids
    }

    // ── Public API ───────────────────────────────────────────────────────────

    /** Returns flat list of token IDs (no CLS/SEP, no padding). */
    fun tokenize(text: String): List<Int> {
        val cjkSpaced = addCjkSpaces(text)
        val words = cjkSpaced.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val ids = mutableListOf<Int>()
        for (word in words) {
            for (piece in splitOnPunct(word)) {
                if (piece.isEmpty()) continue
                ids += wordpieceIds(piece)
            }
        }
        return ids
    }

    /**
     * Returns (inputIds, attentionMask, tokenTypeIds), each LongArray[MAX_LEN].
     * Format: [CLS] + tokens (truncated) + [SEP] + [PAD]...
     */
    fun encode(text: String): Triple<LongArray, LongArray, LongArray> {
        val rawIds = tokenize(text)
        val maxContent = MAX_LEN - 2
        val tokens = if (rawIds.size > maxContent) rawIds.subList(0, maxContent) else rawIds

        val inputIds     = LongArray(MAX_LEN) { PAD_ID.toLong() }
        val attentionMask = LongArray(MAX_LEN) { 0L }
        val tokenTypeIds  = LongArray(MAX_LEN) { 0L }

        inputIds[0] = CLS_ID.toLong(); attentionMask[0] = 1L
        tokens.forEachIndexed { i, id ->
            inputIds[i + 1]      = id.toLong()
            attentionMask[i + 1] = 1L
        }
        val sepIdx = tokens.size + 1
        inputIds[sepIdx] = SEP_ID.toLong(); attentionMask[sepIdx] = 1L

        // 검증용 로그 (나중에 제거) ← return 앞으로
        android.util.Log.d("BertTokenizer", "inputIds 앞30: ${inputIds.toList().take(30)}")

        return Triple(inputIds, attentionMask, tokenTypeIds)
    }
}
