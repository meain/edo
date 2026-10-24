package com.edo.app.ui.chat

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.edo.app.llm.Block
import com.edo.app.llm.Role
import java.io.File

private const val MAX_TOOL_ARGS = 300
private const val MAX_TOOL_RESULT = 600

/**
 * The chat as Markdown for sharing. Tool calls and results are cut short, attached files and
 * images are named rather than inlined, and tool-result-only messages add no heading of their own.
 */
internal fun chatMarkdown(title: String, messages: List<UiMessage>): String = buildString {
    appendLine("# ${title.ifBlank { "Chat" }}")
    for (msg in messages) {
        if (msg.role == Role.System) continue
        val results = msg.blocks.filterIsInstance<Block.ToolResult>()
        if (results.isNotEmpty() && msg.blocks.size == results.size) {
            for (r in results) {
                appendLine()
                appendLine("> Result${if (r.isError) " (error)" else ""}: " + oneLine(r.content, MAX_TOOL_RESULT))
            }
            continue
        }
        appendLine()
        appendLine(if (msg.role == Role.User) "## You" else "## Assistant")
        for (b in msg.blocks) {
            when (b) {
                is Block.Text -> {
                    appendLine()
                    if (msg.role == Role.User) {
                        val (files, text) = splitAttachedFiles(b.text)
                        for (f in files) appendLine("_Attached file: ${f.name}_\n")
                        if (text.isNotEmpty()) appendLine(text)
                    } else {
                        appendLine(b.text.trim())
                    }
                }
                is Block.Image -> { appendLine(); appendLine("_[image]_") }
                is Block.ToolUse -> { appendLine(); appendLine("> Tool: `${b.name}` ${oneLine(b.argsJson, MAX_TOOL_ARGS)}") }
                is Block.ToolResult -> Unit
            }
        }
    }
}

private fun oneLine(s: String, max: Int): String {
    val flat = s.replace(Regex("\\s+"), " ").trim()
    return if (flat.length > max) flat.take(max) + " …" else flat
}

/** Hands [markdown] to the share sheet as a `.md` file; it must live under a directory declared in `file_paths.xml`. */
internal fun shareMarkdown(context: Context, title: String, markdown: String) {
    val uri = runCatching {
        val dir = File(context.cacheDir, "open").apply { mkdirs() }
        val safe = title.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().take(40).ifBlank { "chat" }
        val file = File(dir, "$safe.md").apply { writeText(markdown) }
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    }.getOrElse {
        android.widget.Toast.makeText(context, "Couldn't share chat", android.widget.Toast.LENGTH_SHORT).show()
        return
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/markdown"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, markdown)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share chat"))
}
