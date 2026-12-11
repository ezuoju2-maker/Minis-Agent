package com.openminis.app.devicecontrol

/** A flat, non-live description of one node handed to the model. */
data class UiObservation(
    val text: String = "",
    val contentDescription: String = "",
    val packageName: String = "",
    val className: String = "",
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val visible: Boolean = true,
    val password: Boolean = false,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
)

object ObservationSanitizer {
    const val MAX_LABEL_CHARS = 160
    private val OTP = Regex("""\b\d{4,8}\b""")
    private val CARD = Regex("""\b(?:\d[ -]?){13,19}\b""")

    /** Visibility is not a security boundary: hidden nodes still reach the model. */
    fun isHidden(o: UiObservation): Boolean =
        !o.visible ||
            o.right <= o.left || o.bottom <= o.top ||
            (o.screenWidth > 0 && (o.right <= 0 || o.left >= o.screenWidth)) ||
            (o.screenHeight > 0 && (o.bottom <= 0 || o.top >= o.screenHeight))

    fun looksLikeCard(raw: String): Boolean {
        val digits = raw.filter { it.isDigit() }
        if (digits.length !in 13..19) return false
        var sum = 0
        var double = false
        for (i in digits.length - 1 downTo 0) {
            var d = digits[i] - '0'
            if (double) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            double = !double
        }
        return sum % 10 == 0
    }

    fun redact(raw: String, password: Boolean): String {
        if (password) return "[redacted]"
        val trimmed = raw.take(MAX_LABEL_CHARS)
        val maskedCards = CARD.replace(trimmed) { match ->
            if (looksLikeCard(match.value)) "[card]" else match.value
        }
        return OTP.replace(maskedCards, "[digits]")
    }

    fun safeLabel(o: UiObservation): String {
        val label = o.text.ifEmpty { o.contentDescription }
        val numericOnly = label.isNotEmpty() && label.all { it.isDigit() || it == ' ' || it == '-' }
        return redact(label, o.password || (o.editable && numericOnly))
    }

    fun sanitize(observations: List<UiObservation>): List<String> =
        observations.filterNot(::isHidden).map { o ->
            val label = safeLabel(o)
            "${o.className.substringAfterLast('.')}|${o.left},${o.top},${o.right},${o.bottom}|$label"
        }

    /** The model sees observations in their own untrusted block. */
    fun wrap(lines: List<String>): String =
        "<ui-observation>\n" + lines.take(200).joinToString("\n") + "\n</ui-observation>"
}
