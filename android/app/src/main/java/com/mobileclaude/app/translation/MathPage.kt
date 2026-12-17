package com.mobileclaude.app.translation

private fun esc(s: String) = s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
    .replace("\"","&quot;").replace("'","&#39;")

internal fun mathPage(parts: List<Passage>, font: Int, color: String): String = buildString {
    append("""<!doctype html><html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'self'; font-src 'self'; style-src 'self' 'unsafe-inline'; base-uri 'none'; form-action 'none'">
        <link rel="stylesheet" href="katex.min.css">
        <style>
        html,body{margin:0;padding:0;background:transparent}
        #paper{color:$color;font:${font}px/1.58 sans-serif;white-space:pre-wrap;overflow-wrap:anywhere;padding:1px 0 3px}
        .formula{display:inline-block;max-width:100%;vertical-align:middle;white-space:nowrap;overflow-x:auto;overflow-y:hidden;padding:3px 0}
        .formula.display{display:block;text-align:center;margin:6px 0;padding:8px 0}
        .katex{font-size:1.06em;white-space:nowrap;overflow-wrap:normal}
        .katex-display{margin:0;display:inline-block;min-width:100%}
        .katex-display>.katex{text-align:left}
        .katex-display>.katex>.katex-html{text-align:center}
        ::selection{background:rgba(42,137,255,.26)}
        </style></head><body><main id="paper">""")
    for (p in parts) {
        if (p.tex == null) append("<span>")
        else {
            val style = if (p.display) "formula display" else "formula"
            append("""<span class="$style" data-raw="${esc(p.raw)}" data-tex="${esc(p.tex)}">""")
        }
        append(esc(p.raw))
        append("</span>")
    }
    append("""</main><script src="katex.min.js"></script><script src="paper.js"></script></body></html>""")
}
