package com.abdhazarvi.pdftextextractor

import java.text.Normalizer

/**
 * Repairs Arabic/Urdu text that PDF text layers commonly mangle.
 *
 * Two problems show up again and again:
 *  1. Glyphs are exported in the Arabic Presentation Forms blocks (U+FB50..U+FEFF),
 *     so words are stored as contextual/ligature glyphs instead of base letters.
 *  2. Right-to-left text is stored in visual (left-to-right) order, so words and
 *     sentences come out reversed.
 */
internal object ArabicText {

    private val LINE_BREAK = Regex("\\r\\n|\\r|\\n")

    fun hasRtl(text: String): Boolean = text.codePoints().anyMatch { isRtlCodePoint(it) }

    /** Folds presentation-form glyphs back to their base letters (NFKC). */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC)

    /**
     * Normalizes and reorders every line of a page of extracted text.
     * Pure LTR lines are returned unchanged.
     */
    fun repair(text: String): String =
        text.split(LINE_BREAK).joinToString("\n") { line ->
            toLogicalOrder(normalize(line))
        }

    /**
     * Converts one visually ordered line back to logical Unicode order by mirroring
     * the paragraph and then undoing the mirroring of embedded LTR runs (Latin words,
     * digits), which the PDF already stores left-to-right.
     */
    fun toLogicalOrder(line: String): String {
        if (!hasRtl(line)) return line

        var rtlCount = 0
        var ltrCount = 0
        line.codePoints().forEach { cp ->
            when {
                isRtlCodePoint(cp) -> rtlCount++
                isStrongLtrCodePoint(cp) -> ltrCount++
            }
        }
        // Only mirror paragraphs whose base direction is RTL.
        if (rtlCount <= ltrCount) return line

        val units = graphemeClusters(line)
        units.reverse()
        var i = 0
        while (i < units.size) {
            if (isStrongLtr(units[i])) {
                var j = i
                while (j < units.size && isStrongLtr(units[j])) j++
                units.subList(i, j).reverse()
                i = j
            } else {
                i++
            }
        }
        return units.joinToString("")
    }

    private fun isRtlCodePoint(cp: Int): Boolean = when (cp) {
        in 0x0590..0x05FF,   // Hebrew
        in 0x0600..0x06FF,   // Arabic
        in 0x0700..0x074F,   // Syriac
        in 0x0750..0x077F,   // Arabic Supplement
        in 0x0780..0x07BF,   // Thaana
        in 0x07C0..0x07FF,   // NKo
        in 0x08A0..0x08FF,   // Arabic Extended-A
        in 0xFB1D..0xFB4F,   // Hebrew Presentation Forms
        in 0xFB50..0xFDFF,   // Arabic Presentation Forms-A
        in 0xFE70..0xFEFF -> true // Arabic Presentation Forms-B
        else -> false
    }

    private fun isStrongLtrCodePoint(cp: Int): Boolean = when (cp) {
        in 0x0030..0x0039,   // ASCII digits
        in 0x0041..0x005A,   // A-Z
        in 0x0061..0x007A,   // a-z
        in 0x00C0..0x024F,   // Latin-1 Supplement / Latin Extended
        in 0x0660..0x0669,   // Arabic-Indic digits
        in 0x06F0..0x06F9 -> true // Extended Arabic-Indic digits
        else -> false
    }

    private fun isStrongLtr(unit: String): Boolean = isStrongLtrCodePoint(unit.codePointAt(0))

    private fun isCombining(cp: Int): Boolean {
        // ZWNJ / ZWJ / LRM / RLM and every Unicode combining mark stay with the
        // base character they modify so mirroring does not detach them.
        if (cp == 0x200C || cp == 0x200D || cp == 0x200E || cp == 0x200F) return true
        return when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }
    }

    private fun graphemeClusters(text: String): MutableList<String> {
        val cps = text.codePoints().toArray()
        val out = ArrayList<String>(cps.size)
        var i = 0
        while (i < cps.size) {
            val sb = StringBuilder()
            sb.appendCodePoint(cps[i]); i++
            while (i < cps.size && isCombining(cps[i])) {
                sb.appendCodePoint(cps[i]); i++
            }
            out += sb.toString()
        }
        return out
    }
}
