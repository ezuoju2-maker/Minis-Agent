package com.openminis.app.browser

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserPasswordRedactionTest {

    private val js = ProductionSources.read("browser/BrowserUseJS.kt")

    private val backbone = js.substringAfter("fun getBackbone(").substringBefore("\n    fun ")

    @Test
    fun `the snapshot redacts a password field's value at capture`() {
        assertTrue(
            backbone.contains(
                "val = o.el.value ? (o.el.type === 'password' ? '[redacted]' : String(o.el.value).substring(0, 60)) : null;",
            ),
        )
    }

    @Test
    fun `the snapshot still reports that a password field is filled`() {
        assertTrue(backbone.contains("out.input = (typ || 'text') + (val ? ' val=' + val : '')"))
        assertTrue(backbone.contains("(o.el.type === 'password' ? '[redacted]'"))
    }

    @Test
    fun `a field value is read only to redact it or to confirm our own typing`() {
        val reads = Regex("""el\.value(?!\s*=[^=])""").findAll(js).map { m ->
            js.substring(maxOf(0, m.range.first - 60), minOf(js.length, m.range.last + 60))
        }.toList()
        assertEquals(
            "unexpected el.value read — redact password fields before it leaves the page:\n" +
                reads.joinToString("\n---\n"),
            3,
            reads.size,
        )
        assertTrue(reads.all { "[redacted]" in it || "isField ? el.value" in it })
    }

    @Test
    fun `typing reports only a truncated echo, never the whole field`() {
        val type = js.substringAfter("fun type(").substringBefore("fun elementPoint(")
        assertTrue(type.contains("var now = isField ? el.value : (isCE ? el.innerText : el.textContent);"))
        assertTrue(type.contains("value: String(now || '').substring(0, 80)"))
    }
}
