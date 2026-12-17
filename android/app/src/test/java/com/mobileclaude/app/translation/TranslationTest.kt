package com.mobileclaude.app.translation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TranslationTest {
    @Test fun preserveInlineAndDisplayMathExactly() {
        val price = '$'
        val first = "\\(x^2+1\\)"
        val fraction = "$price$price\\frac{a_1}{\\sqrt{b}}$price$price"
        val q = ProtectedQuestion("Find $first and compare with $fraction.")
        assertEquals("Find [[CLM0]] and compare with [[CLM1]].",q.content)
        assertEquals("求 $first，与 $fraction 比较。",q.restore("求 [[CLM0]]，与 [[CLM1]] 比较。"))
        assertEquals(listOf(false,true),passages(q.source).filter { it.tex != null }.map { it.display })
    }

    @Test fun mathAndCurrencyStayDistinct() {
        val d = '$'
        val text = "Pay ${d}10 and ${d}20. Given ${d}x+1$d and \\[y^2\\], compare x + 3 = 7."
        val tokens = passages(text)
        assertEquals(listOf("x+1","y^2","x + 3 = 7"),tokens.mapNotNull { it.tex })
        assertEquals(text,tokens.joinToString("") { it.raw })
        assertTrue(ProtectedQuestion("\\frac{1}{2}").onlyMath)
        assertFalse(ProtectedQuestion("Given x_1, solve.").onlyMath)
    }

    @Test fun formulaErrorsFailClosedAndMarkupCannotRun() {
        val q = ProtectedQuestion("Find \\(a/b\\)")
        for (bad in listOf("漏掉","[[CLM0]][[CLM0]]","[[CLM99]]")) {
            assertThrows(TranslationError::class.java) { q.restore(bad) }
        }
        val html = mathPage(passages("<img src=x onerror=bad()> \\(a<8\\)"),15,"#123456")
        assertFalse(html.contains("<img"))
        assertTrue(html.contains("a&lt;8"))
        assertTrue(html.contains("default-src 'none'"))
        assertEquals(0,passages("Unfinished \\( test").count { it.tex != null })
    }

    @Test fun mathOnlyInputAndPreexistingMarkersArePreserved() {
        val q = ProtectedQuestion("Given [[CLM0]], let x = 9")
        assertEquals("Given [[CLM0]], let [[CLMX0]]",q.content)
        assertEquals(q.source,q.restore(q.content))
        assertTrue(ProtectedQuestion("\\[\\sum_{i=1}^n a_i\\]").onlyMath)
    }

    @Test fun requestDoesNotContainHistoryOrCredentials() {
        val body=QwenTranslator.body("What time is it?")
        assertEquals("qwen3.7-flash",body.getString("model"))
        assertFalse(body.getBoolean("enable_thinking"))
        assertEquals(2,body.getJSONArray("messages").length())
        assertEquals("What time is it?",body.getJSONArray("messages").getJSONObject(1).getString("content"))
        assertFalse(body.has("api_key"))
        assertFalse(QwenTranslator.validKey("key-with-a-line\nbreak"))
    }

    @Test fun responsesAreValidatedAndProviderErrorsDoNotLeak() {
        val good = """{"choices":[{"message":{"content":" 译文 "},"finish_reason":"stop"}]}"""
        assertEquals("译文",QwenTranslator.parse(200,good))
        for (code in listOf(301,400,401,403,429,500,200)) {
            val e = assertThrows(TranslationError::class.java) { QwenTranslator.parse(code,"sensitive") }
            assertFalse(e.message!!.contains("sensitive"))
        }
        assertThrows(TranslationError::class.java) { QwenTranslator.parse(200,good.replace("stop","length")) }
    }
}
