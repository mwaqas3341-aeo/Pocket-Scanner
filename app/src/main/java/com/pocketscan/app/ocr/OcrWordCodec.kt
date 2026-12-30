package com.pocketscan.app.ocr

/**
 * Compact, dependency-free serialisation of a page's OCR word boxes.
 *
 * Stored in Room next to the page so a cached OCR pass can be turned into a PDF
 * text layer later without re-running recognition.
 *
 * Format (v1):
 * ```
 * <bitmapWidth>,<bitmapHeight>
 * <left>,<top>,<right>,<bottom>\t<escaped word>
 * ...
 * ```
 * The header records the dimensions of the bitmap the boxes belong to, so the
 * layer can be scaled correctly even if the PDF renders the image at another size.
 */
object OcrWordCodec {

    data class Decoded(
        val width: Int,
        val height: Int,
        val words: List<OcrWord>
    )

    fun encode(width: Int, height: Int, words: List<OcrWord>): String {
        val builder = StringBuilder()
        builder.append(width).append(',').append(height).append('\n')
        for (word in words) {
            builder.append(word.left.toInt()).append(',')
                .append(word.top.toInt()).append(',')
                .append(word.right.toInt()).append(',')
                .append(word.bottom.toInt()).append('\t')
                .append(escape(word.text))
                .append('\n')
        }
        return builder.toString()
    }

    fun decode(raw: String?): Decoded? {
        if (raw.isNullOrBlank()) return null
        val lines = raw.split('\n')
        if (lines.isEmpty()) return null

        val header = lines[0].split(',')
        if (header.size != 2) return null
        val width = header[0].trim().toIntOrNull() ?: return null
        val height = header[1].trim().toIntOrNull() ?: return null

        val words = ArrayList<OcrWord>(lines.size)
        for (index in 1 until lines.size) {
            val line = lines[index]
            if (line.isBlank()) continue
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val box = line.substring(0, tab).split(',')
            if (box.size != 4) continue
            val left = box[0].toFloatOrNull() ?: continue
            val top = box[1].toFloatOrNull() ?: continue
            val right = box[2].toFloatOrNull() ?: continue
            val bottom = box[3].toFloatOrNull() ?: continue
            val text = unescape(line.substring(tab + 1))
            if (text.isBlank()) continue
            words += OcrWord(text, left, top, right, bottom)
        }
        return Decoded(width, height, words)
    }

    internal fun escape(value: String): String {
        val out = StringBuilder(value.length)
        for (char in value) {
            when (char) {
                '\\' -> out.append("\\\\")
                '\t' -> out.append("\\t")
                '\n' -> out.append("\\n")
                '\r' -> Unit
                else -> out.append(char)
            }
        }
        return out.toString()
    }

    internal fun unescape(value: String): String {
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (char == '\\' && index + 1 < value.length) {
                when (value[index + 1]) {
                    '\\' -> out.append('\\')
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    else -> out.append(value[index + 1])
                }
                index += 2
            } else {
                out.append(char)
                index++
            }
        }
        return out.toString()
    }
}
