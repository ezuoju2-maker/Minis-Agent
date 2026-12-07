package com.openminis.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSchemaDeterminismTest {

    private fun def(params: Map<String, AgentToolParam>) = AgentToolDefinition(
        name = "demo",
        description = "demo",
        parameters = params,
        required = listOf("z", "a"),
        propertyOrdering = listOf("z", "a"),
    )

    private val a = AgentToolParam("integer", "A")
    private val z = AgentToolParam("string", "Z")

    @Test
    fun `parameter wire order is canonical regardless of insertion order`() {
        val first = def(linkedMapOf("z" to z, "a" to a))
        val second = def(linkedMapOf("a" to a, "z" to z))
        assertEquals(listOf("a", "z"), first.canonicalPropertyNames())
        assertEquals(first.canonicalPropertyNames(), second.canonicalPropertyNames())
    }

    @Test
    fun `the three provider shapes agree on the property set`() {
        val first = def(linkedMapOf("z" to z, "a" to a))
        val second = def(linkedMapOf("a" to a, "z" to z))
        assertEquals(first.toAnthropicJson().toString(), second.toAnthropicJson().toString())
        assertEquals(first.toGeminiJson().toString(), second.toGeminiJson().toString())
        assertEquals(first.toOpenAIJson().toString(), second.toOpenAIJson().toString())
    }

    @Test
    fun `gemini keeps its explicit property ordering hint`() {
        val g = def(linkedMapOf("z" to z, "a" to a)).toGeminiJson()
        val ordering = g.getJSONObject("parameters").getJSONArray("propertyOrdering")
        assertEquals("z", ordering.getString(0))
        assertEquals("a", ordering.getString(1))
    }

    @Test
    fun `nested object properties are written in a stable order too`() {
        val n1 = AgentSchemaNode.Obj(
            properties = listOf("z" to AgentSchemaNode.Str("Z"), "a" to AgentSchemaNode.Integer("A")),
        )
        val n2 = AgentSchemaNode.Obj(
            properties = listOf("a" to AgentSchemaNode.Integer("A"), "z" to AgentSchemaNode.Str("Z")),
        )
        assertEquals(n1.toJsonSchema(false).toString(), n2.toJsonSchema(false).toString())
        assertEquals(n1.toJsonSchema(true).toString(), n2.toJsonSchema(true).toString())
        assertTrue(n1.toJsonSchema(false).has("properties"))
    }
}
