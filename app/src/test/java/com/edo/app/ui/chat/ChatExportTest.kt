package com.edo.app.ui.chat

import com.edo.app.llm.Block
import com.edo.app.llm.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExportTest {

    @Test
    fun rendersTurnsToolsAndAttachments() {
        val md = chatMarkdown(
            "Plan",
            listOf(
                UiMessage(1, Role.User, listOf(Block.Text(attachedFileBlock("a.txt", "secret body") + "read it"))),
                UiMessage(2, Role.Assistant, listOf(Block.Text("Sure."), Block.ToolUse("t1", "read", """{"path":"a.txt"}"""))),
                UiMessage(3, Role.User, listOf(Block.ToolResult("t1", "line one\nline two"))),
                UiMessage(4, Role.Assistant, listOf(Block.Text("Done."))),
            ),
        )
        assertTrue(md.startsWith("# Plan"))
        assertTrue(md.contains("## You"))
        assertTrue(md.contains("_Attached file: a.txt_"))
        assertFalse(md.contains("secret body"))
        assertTrue(md.contains("> Tool: `read` {\"path\":\"a.txt\"}"))
        assertTrue(md.contains("> Result: line one line two"))
        // A tool-result message is not a "You" turn.
        assertEquals(1, Regex("## You").findAll(md).count())
        assertEquals(2, Regex("## Assistant").findAll(md).count())
    }
}
