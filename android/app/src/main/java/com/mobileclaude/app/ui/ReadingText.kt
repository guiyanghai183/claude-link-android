package com.mobileclaude.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.util.TypedValue
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.*
import android.widget.TextView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mobileclaude.app.translation.*
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.util.Locale

private const val TRANSLATE = 0x0143ac71
private const val ORIGIN = "https://appassets.androidplatform.net/math/"

private class TranslateAction(
    private val delegate: ActionMode.Callback? = null,
    val translate: (ActionMode) -> Unit
) : ActionMode.Callback2() {
    private fun add(menu: Menu) {
        if (menu.findItem(TRANSLATE) == null) {
            menu.add(Menu.NONE,TRANSLATE,1,"翻译").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        }
    }
    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        if (delegate?.onCreateActionMode(mode,menu) == false) return false
        add(menu)
        return true
    }
    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
        val changed = delegate?.onPrepareActionMode(mode,menu) ?: false
        add(menu)
        return changed
    }
    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        if (item.itemId != TRANSLATE) return delegate?.onActionItemClicked(mode,item) ?: false
        translate(mode)
        return true
    }
    override fun onDestroyActionMode(mode: ActionMode) { delegate?.onDestroyActionMode(mode) }
    override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
        val parent = delegate as? ActionMode.Callback2
        if (parent != null) parent.onGetContentRect(mode,view,outRect)
        else super.onGetContentRect(mode,view,outRect)
    }
}

@SuppressLint("SetJavaScriptEnabled")
private class FormulaView(context: Context) : WebView(context) {
    var translate: ((String) -> Unit)? = null
    var measured: (Int) -> Unit = {}
    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            javaScriptEnabled = true
            domStorageEnabled = false
            textZoom = 100
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val file = request.url.toString().removePrefix(ORIGIN)
                val type = when (file) {
                    "katex.min.js","paper.js" -> "application/javascript"
                    "katex.min.css" -> "text/css"
                    else -> if (file.matches(Regex("fonts/KaTeX_[a-zA-Z0-9-]+[.]woff2"))) "font/woff2" else null
                }
                if (type != null && request.url.toString() == ORIGIN + file) {
                    val stream = runCatching { context.assets.open("math/$file") }.getOrNull()
                    if (stream != null) return WebResourceResponse(type, if (type == "font/woff2") null else "utf-8",stream)
                }
                return WebResourceResponse("text/plain","utf-8",403,"Blocked",emptyMap(),ByteArrayInputStream(ByteArray(0)))
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView, title: String?) {
                title?.takeIf { it.startsWith("height-") }?.substringAfter('-')?.toIntOrNull()
                    ?.takeIf { it > 0 }?.let { measured(it.coerceAtMost(4800)) }
            }
            override fun onConsoleMessage(message: ConsoleMessage?) = true
        }
    }

    override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? {
        if (translate == null) return super.startActionMode(callback,type)
        return super.startActionMode(TranslateAction(callback) { mode ->
            evaluateJavascript("window.selectedSource ? window.selectedSource() : String(window.getSelection())") { encoded ->
                val source = runCatching { JSONTokener(encoded).nextValue() as? String }.getOrNull()
                mode.finish()
                if (!source.isNullOrBlank()) translate?.invoke(source)
            }
        },type)
    }
}

@Composable
internal fun ReadingText(source: String, font: Int = 15, translate: Boolean = true,
                        monospace: Boolean = false, formulas: Boolean = true) {
    val canTranslate = translate
    val translator = LocalTranslation.current
    val color = LocalContentColor.current.toArgb()
    val scale = LocalDensity.current.fontScale
    val parts = remember(source,formulas) { if (formulas) passages(source) else emptyList() }
    if (parts.none { it.tex != null }) {
        AndroidView(factory = { ctx ->
            TextView(ctx).apply {
                setTextIsSelectable(true)
                setPadding(0,0,0,0)
                includeFontPadding = false
                setLineSpacing(0f,1.23f)
                if (monospace) typeface = Typeface.MONOSPACE
                if (translate) customSelectionActionModeCallback = TranslateAction { mode ->
                    val a = minOf(selectionStart,selectionEnd)
                    val b = maxOf(selectionStart,selectionEnd)
                    if (a >= 0 && b > a && b <= text.length) {
                        val chosen = text.subSequence(a,b).toString()
                        mode.finish()
                        translator.open(chosen)
                    }
                }
            }
        },modifier = Modifier.fillMaxWidth(),update = { view ->
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP,font.toFloat())
            view.setTextColor(color)
            if (view.text.toString() != source) view.text = source
        })
        return
    }
    val tint = String.format(Locale.ROOT,"#%06x",color and 0xffffff)
    val html = remember(parts,font,scale,tint) { mathPage(parts,(font*scale).toInt(),tint) }
    var height by remember(html) { mutableIntStateOf(48) }
    key(html) {
        AndroidView(factory = { context ->
            FormulaView(context).apply {
                this.translate = if (canTranslate) translator::open else null
                measured = { height = it+2 }
                loadDataWithBaseURL(ORIGIN,html,"text/html","utf-8",null)
            }
        },modifier = Modifier.fillMaxWidth().height(height.dp),
            onRelease = { view ->
                view.translate = null
                view.measured = {}
                view.stopLoading()
                view.destroy()
            }, update = {})
    }
}
