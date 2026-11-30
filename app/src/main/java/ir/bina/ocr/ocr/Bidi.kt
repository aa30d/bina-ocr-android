package ir.bina.ocr.ocr

import java.text.Normalizer

/**
 * Port of the model repository's `rtl.py`.
 *
 * The CTC reader sees a line left to right and emits characters in visual
 * order. `flip` converts visual order to logical order (and back, it is its own
 * inverse): a right-to-left line reverses its units, where a unit is a run of
 * Latin/digit text or a single other cluster; a left-to-right line reverses the
 * right-to-left runs inside it. Combining marks stay attached to their base
 * character and brackets are mirrored the way a renderer draws them.
 */
object Bidi {

    private val MIRROR: Map<Char, Char> = mapOf(
        '(' to ')', ')' to '(',
        '[' to ']', ']' to '[',
        '{' to '}', '}' to '{',
        '<' to '>', '>' to '<',
        '«' to '»', '»' to '«',
        '‹' to '›', '›' to '‹',
    )

    private const val TATWEEL = '\u0640'

    fun isRtl(c: Char): Boolean {
        val direction = Character.getDirectionality(c)
        return direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
            direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }

    private fun isLtr(c: Char): Boolean {
        val direction = Character.getDirectionality(c)
        return direction == Character.DIRECTIONALITY_LEFT_TO_RIGHT ||
            direction == Character.DIRECTIONALITY_EUROPEAN_NUMBER ||
            direction == Character.DIRECTIONALITY_ARABIC_NUMBER
    }

    private fun isMark(c: Char): Boolean {
        val type = Character.getType(c)
        return type == Character.NON_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt()
    }

    fun hasRtl(text: String): Boolean = text.any { isRtl(it) }

    fun rtlBase(text: String): Boolean {
        var rtl = 0
        var ltr = 0
        for (c in text) {
            if (isRtl(c)) {
                rtl++
            } else if (Character.getDirectionality(c) == Character.DIRECTIONALITY_LEFT_TO_RIGHT) {
                ltr++
            }
        }
        return rtl > ltr
    }

    /** Presentation forms to base letters; no tatweel, no orphan combining marks. */
    fun normalize(text: String): String {
        val out = StringBuilder(text.length)
        for (c in text) {
            val code = c.code
            if (code in 0xFB1D..0xFDFF || code in 0xFE70..0xFEFF) {
                out.append(Normalizer.normalize(c.toString(), Normalizer.Form.NFKC))
            } else if (c != TATWEEL && (out.isNotEmpty() || !isMark(c))) {
                out.append(c)
            }
        }
        return out.toString()
    }

    private fun clusters(text: String): List<String> {
        val out = ArrayList<String>(text.length)
        for (c in text) {
            if (out.isNotEmpty() && isMark(c)) {
                out[out.size - 1] = out[out.size - 1] + c
            } else {
                out.add(c.toString())
            }
        }
        return out
    }

    private fun kind(cluster: String): Char {
        val first = cluster[0]
        return when {
            isRtl(first) -> 'R'
            isLtr(first) -> 'L'
            else -> 'N'
        }
    }

    /** Spans from a [strong] cluster to the last strong cluster before a [stop]. */
    private fun runs(kinds: List<Char>, strong: Char, stop: Set<Char>): List<Pair<Int, Int>> {
        val spans = ArrayList<Pair<Int, Int>>()
        var start = -1
        var last = -1
        for (i in 0..kinds.size) {
            val current = if (i < kinds.size) kinds[i] else '#'
            if (current == strong) {
                if (start < 0) start = i
                last = i
            } else if (current in stop || current == '#') {
                if (start >= 0) spans.add(start to last + 1)
                start = -1
                last = -1
            }
        }
        return spans
    }

    private fun mirrorCluster(cluster: String): String {
        val mapped = MIRROR[cluster[0]] ?: cluster[0]
        return if (cluster.length == 1) mapped.toString() else mapped.toString() + cluster.substring(1)
    }

    /**
     * Logical <=> visual conversion. [baseRtl] is the paragraph direction; when
     * null the majority script of the line decides it. The recognizer always
     * reads a line as a right-to-left paragraph, matching `inference.py`.
     */
    fun flip(text: String, mirror: Boolean = true, baseRtl: Boolean? = null): String {
        if (!hasRtl(text)) return text
        val clusterList = clusters(text)
        val kinds = clusterList.map { kind(it) }
        val paragraphRtl = baseRtl ?: rtlBase(text)

        if (paragraphRtl) {
            val units = ArrayList<String>(clusterList.size)
            val spans = runs(kinds, 'L', setOf('R')).map { it.first to it.second }
            val all = spans + listOf(clusterList.size to clusterList.size)
            var cursor = 0
            for ((a, b) in all) {
                for (j in cursor until a) {
                    units.add(if (mirror) mirrorCluster(clusterList[j]) else clusterList[j])
                }
                if (a < b) {
                    val sb = StringBuilder()
                    for (j in a until b) sb.append(clusterList[j])
                    units.add(sb.toString())
                }
                cursor = b
            }
            units.reverse()
            return units.joinToString("")
        }

        val out = clusterList.toMutableList()
        for ((a, b) in runs(kinds, 'R', setOf('L'))) {
            var left = a
            var right = b - 1
            while (left <= right) {
                val leftCluster = clusterList[left]
                val rightCluster = clusterList[right]
                out[left] = if (mirror) mirrorCluster(rightCluster) else rightCluster
                out[right] = if (mirror) mirrorCluster(leftCluster) else leftCluster
                left++
                right--
            }
        }
        return out.joinToString("")
    }
}
