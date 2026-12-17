package com.mobileclaude.app.translation

internal data class Passage(val raw: String, val tex: String? = null, val display: Boolean = false)

private val environments = listOf("aligned","align","align*","equation","equation*","gather","gather*","cases","matrix","pmatrix","bmatrix")
private val plainExpression = Regex(
    """(?<![\p{L}\d_])(?:[A-Za-z]|\d+(?:\.\d+)?)(?:[_^](?:\{[^{}\n]{1,36}}|[A-Za-z0-9]+))?(?:[ \t]*[+\-*/=<>×÷≤≥±][ \t]*(?:\d+(?:\.\d+)?[a-zA-Z]?|[A-Za-z])(?:[_^](?:\{[^{}\n]{1,36}}|[A-Za-z0-9]+))?)+(?![\p{L}\d_])"""
)
private val bareTex = Regex("""\\(?:[dt]?frac\s*\{[^{}\n]{1,80}}\s*\{[^{}\n]{1,80}}|sqrt(?:\[\d+])?\s*\{[^{}\n]{1,100}})|(?<![\p{L}\d_])[a-zA-Z][_^](?:\{[^{}\n]{1,36}}|\d+)(?![\p{L}\d_])""")

private fun String.escaped(pos: Int): Boolean {
    var i = pos
    while (i > 0 && this[i-1] == '\\') i--
    return (pos-i)%2 == 1
}

internal fun passages(text: String): List<Passage> {
    val parts = mutableListOf<Passage>()
    var plain = 0
    var pos = 0
    fun flush(end: Int) {
        if (end > plain) parts.add(Passage(text.substring(plain,end)))
    }
    while (pos < text.length && parts.size < 256) {
        val c = text[pos]
        if (c == '`') {
            val code = if (text.startsWith("```",pos)) "```" else "`"
            val end = text.indexOf(code,pos+code.length)
            pos = if (end < 0) pos+1 else end+code.length
            continue
        }
        var left = ""
        var right = ""
        var block = false
        if ((c == '\\' || c == '$') && !text.escaped(pos)) {
            when {
                text.startsWith("$$",pos) -> { left = "$$"; right = left; block = true }
                c == '$' && text.getOrNull(pos+1)?.isWhitespace() == false -> { left = "$"; right = left }
                text.startsWith("\\(",pos) -> { left = "\\("; right = "\\)" }
                text.startsWith("\\[",pos) -> { left = "\\["; right = "\\]"; block = true }
                text.startsWith("\\begin{",pos) -> {
                    val env = environments.firstOrNull { text.startsWith("\\begin{$it}",pos) }
                    if (env != null) { left = "\\begin{$env}"; right = "\\end{$env}"; block = true }
                }
            }
        }
        if (left.isNotEmpty()) {
            val start = pos + left.length
            var end = start
            while (end < text.length && end-start < 6000) {
                if (left == "$" && text[end] == '\n') break
                if (text.startsWith(right,end) && !text.escaped(end)) {
                    val body = text.substring(start,end)
                    val currency = left == "$" && (body.lastOrNull()?.isWhitespace() == true ||
                        text.getOrNull(end+1)?.isDigit() == true || body.matches(Regex("""\d+(?:\.\d+)?[ ,]+[A-Za-z ]+""")))
                    if (!currency && body.isNotBlank()) {
                        val raw = text.substring(pos,end+right.length)
                        flush(pos)
                        parts.add(Passage(raw,if (left.startsWith("\\begin")) raw else body.trim(),block))
                        plain = end+right.length
                        pos = plain-1
                    }
                    break
                }
                end++
            }
        } else if (c == '\\' || c.isLetterOrDigit() && (pos == 0 || !text[pos-1].isLetterOrDigit())) {
            val expression = plainExpression.matchAt(text,pos)?.takeIf {
                val s = it.value
                s.any { ch -> ch in "=^<>≤≥×÷±" } || s.any { ch -> ch == '+' || ch == '*' } && s.any(Char::isDigit)
            } ?: bareTex.matchAt(text,pos)
            if (expression != null) {
                flush(pos)
                parts.add(Passage(expression.value,expression.value))
                plain = expression.range.last+1
                pos = plain-1
            }
        }
        pos++
    }
    flush(text.length)
    return parts
}

// Opaque placeholders preserve formulas exactly, including whitespace, commands and delimiters.
internal class ProtectedQuestion(val source: String) {
    private val pieces = passages(source)
    private val formulas = pieces.filter { it.tex != null }
    private val prefix = generateSequence("CLM") { it + "X" }.first { !source.contains("[[$it") }
    private val pattern = Regex("""\[\[$prefix(\d+)]]""")
    val content: String = buildString {
        var index = 0
        for (piece in pieces) append(if (piece.tex == null) piece.raw else "[[$prefix${index++}]]")
    }
    val onlyMath = formulas.isNotEmpty() && pieces.filter { it.tex == null }.none { p -> p.raw.any(Char::isLetter) }

    fun restore(response: String): String {
        val seen = mutableSetOf<Int>()
        val restored = pattern.replace(response) {
            val index = it.groupValues[1].toIntOrNull()
            if (index == null || index !in formulas.indices || !seen.add(index)) throw TranslationError("公式标记异常，请重试")
            formulas[index].raw
        }
        if (seen.size != formulas.size) throw TranslationError("译文中缺少公式，请重试")
        return restored
    }
}
