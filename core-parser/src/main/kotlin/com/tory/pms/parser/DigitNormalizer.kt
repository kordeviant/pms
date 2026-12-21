package com.tory.pms.parser

object DigitNormalizer {
    private val whitespaceRegex = Regex("[\\t\\r\\n ]+")
    private val zeroWidthChars = charArrayOf('\u200B', '\u200C', '\u200D', '\uFEFF')

    fun normalize(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '۰'..'۹' -> sb.append('0' + (ch - '۰'))
                in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
                'ي', 'ى', 'ئ' -> sb.append('ی')
                'ك' -> sb.append('ک')
                'ة' -> sb.append('ه')
                '٬', '،' -> sb.append(',')
                '٫' -> sb.append('.')
                '٪' -> sb.append('%')
                in zeroWidthChars -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return whitespaceRegex.replace(sb.toString().trim(), " ")
    }

    fun stripNumberSeparators(token: String): Long? {
        val cleaned = token.replace(",", "").replace(".", "").trim()
        return cleaned.toLongOrNull()
    }
}
