package com.tory.pms.ai

import kotlin.math.sqrt

/**
 * Feature extractor & FNV-1a 32-bit hasher.
 * MUST match ml/train_promo_ml.py bit-for-bit so quantized INT8 weights align identically on-device.
 */
object FeatureHasher {
    private val zeroWidthChars = charArrayOf('\u200B', '\u200C', '\u200D', '\uFEFF')
    private val urlRegex = Regex("""(?:https?://)?[a-z0-9\-]+(?:\.[a-z0-9\-]+)+/\S*""", RegexOption.IGNORE_CASE)
    private val codeWordRegex = Regex("""\b[a-z][a-z0-9\-_]{5,}\b""")
    private val digitRunRegex = Regex("""\d+""")
    private val wsRegex = Regex("""\s+""")

    private val keepWords = setOf(
        "snapp", "snappfood", "digikala", "digipay", "okala", "tapsi", "torob", "basalam",
        "filimo", "namava", "fidibo", "technolife", "banimode", "discount", "coupon", "promo",
        "voucher", "today", "tonight", "tomorrow", "until", "expires", "valid", "hours", "days",
        "delivery", "shopping", "travel", "hotel", "flight", "ticket", "market", "grocery", "online"
    )

    fun normalizeForMl(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val code = ch.code
            when {
                code in 0x06F0..0x06F9 -> sb.append(('0'.code + (code - 0x06F0)).toChar())
                code in 0x0660..0x0669 -> sb.append(('0'.code + (code - 0x0660)).toChar())
                ch == 'ي' || ch == 'ى' || ch == 'ئ' -> sb.append('ی')
                ch == 'ك' -> sb.append('ک')
                ch == 'ة' -> sb.append('ه')
                ch == '٬' || ch == '،' -> sb.append(',')
                ch == '٫' -> sb.append('.')
                ch == '٪' -> sb.append('%')
                code in 0x064B..0x065F || code == 0x0670 || code == 0x0640 -> Unit
                ch in zeroWidthChars -> sb.append(' ')
                else -> sb.append(ch.lowercaseChar())
            }
        }
        var s = urlRegex.replace(sb.toString(), " <url> ")
        s = codeWordRegex.replace(s) { m ->
            if (m.value in keepWords) m.value else " <code> "
        }
        return wsRegex.replace(s, " ").trim()
    }

    fun fnv1a32(text: String): Int {
        var h = 0x811C9DC5.toInt()
        val bytes = text.toByteArray(Charsets.UTF_8)
        for (b in bytes) {
            h = h xor (b.toInt() and 0xFF)
            h *= 0x01000193
        }
        return h
    }

    fun extract(rawText: String, dim: Int): Pair<IntArray, FloatArray> {
        val norm = normalizeForMl(rawText)
        if (norm.isEmpty()) return IntArray(0) to FloatArray(0)
        val tokens = norm.split(' ')
        val map = HashMap<Int, Float>(64)

        fun add(key: String, weight: Float) {
            val unsignedHash = fnv1a32(key).toLong() and 0xFFFFFFFFL
            val idx = (unsignedHash % dim.toLong()).toInt()
            map[idx] = (map[idx] ?: 0f) + weight
        }

        for (i in tokens.indices) {
            val tok = tokens[i]
            val shape = digitRunRegex.replace(tok, "#")
            add("w:$shape", 1.5f)
            if (i + 1 < tokens.size) {
                val nextShape = digitRunRegex.replace(tokens[i + 1], "#")
                add("b:${shape}_$nextShape", 1.2f)
            }
            if (tok.length >= 3 && tok != "<url>" && tok != "<code>") {
                val padded = "<$shape>"
                val len = padded.length
                for (n in 3..5) {
                    if (len >= n) {
                        for (j in 0..(len - n)) {
                            add("c$n:${padded.substring(j, j + n)}", 0.4f)
                        }
                    }
                }
            }
        }

        var sumSq = 0f
        for (v in map.values) sumSq += v * v
        if (sumSq <= 0f) return IntArray(0) to FloatArray(0)
        val inv = 1f / sqrt(sumSq)

        val idxs = IntArray(map.size)
        val vals = FloatArray(map.size)
        var pos = 0
        for ((k, v) in map) {
            idxs[pos] = k
            vals[pos] = v * inv
            pos++
        }
        return idxs to vals
    }
}
