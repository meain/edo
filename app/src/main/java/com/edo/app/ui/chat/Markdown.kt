package com.edo.app.ui.chat

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.edo.app.agent.Workspace
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser
import org.commonmark.node.Text as MdText

private val markdownParser: Parser = Parser.builder()
    .extensions(
        listOf(
            // Turns bare URLs / emails into Link nodes, so they render clickable like [text](url).
            AutolinkExtension.create(),
            TablesExtension.create(),
            StrikethroughExtension.create(),
            TaskListItemsExtension.create(),
        )
    )
    .build()

private data class MdCtx(
    val workspace: Workspace? = null,
    val basePath: String = "",
    val loadImages: Boolean = true,
    val onImageClick: ((Bitmap) -> Unit)? = null,
)

/** CommonMark + GFM (tables, strikethrough, task lists) renderer for chat messages. */
@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    workspace: Workspace? = null,
    basePath: String = "",
    loadImages: Boolean = true,
    onImageClick: ((Bitmap) -> Unit)? = null,
) {
    val doc = remember(text) { markdownParser.parse(text) }
    val ctx = remember(workspace, basePath, loadImages, onImageClick) { MdCtx(workspace, basePath, loadImages, onImageClick) }
    Column(modifier = modifier) { RenderBlocks(doc, tight = false, ctx = ctx) }
}

/** Resolve a markdown image destination to a Coil model. Local paths only ever go through
 *  [Workspace.uriFor] (inherits safeSegments + canonical containment); content:// and
 *  absolute/file:// destinations are rejected. Remote http(s) and small data: URIs pass through. */
private fun resolveImageModel(dest: String, ctx: MdCtx): Any? {
    val d = dest.trim()
    if (d.startsWith("https://") || d.startsWith("http://")) return d
    if (d.startsWith("data:image/")) {
        val comma = d.indexOf(',')
        if (comma < 0 || comma > 200 || d.length > 2_800_000) return null
        if (!d.substring(0, comma).endsWith(";base64")) return null
        return runCatching { Base64.decode(d.substring(comma + 1), Base64.DEFAULT) }.getOrNull()
    }
    if (d.contains("://")) return null
    val path = d.substringBefore('#').substringBefore('?').trimStart('/')
    if (path.isEmpty()) return null
    val parts = ArrayDeque<String>()
    for (seg in (ctx.basePath.trim('/') + "/" + path).split('/')) {
        when (seg) { "", "." -> Unit; ".." -> { if (parts.isEmpty()) return null; parts.removeLast() }; else -> parts.addLast(seg) }
    }
    val rel = parts.joinToString("/")
    if (rel.isEmpty()) return null
    return ctx.workspace?.uriFor(rel)
}

@Composable
private fun MarkdownImage(image: Image, ctx: MdCtx) {
    val context = LocalContext.current
    val alt = remember(image) { image.children().filterIsInstance<MdText>().joinToString("") { it.literal } }
    val model = if (ctx.loadImages) remember(image.destination, ctx) { resolveImageModel(image.destination, ctx) } else null
    if (model == null) {
        Text("🖼 ${alt.ifBlank { image.destination }}", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable {
                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(image.destination))) }
            }.padding(vertical = 4.dp))
        return
    }
    val request = remember(model) {
        ImageRequest.Builder(context).data(model).crossfade(true)
            // Wikimedia (and others) reject generic OkHttp UAs with 403.
            .setHeader("User-Agent", "Edo/3.0.1 (Android) Coil")
            .setHeader("Accept", "image/*,*/*;q=0.8")
            .build()
    }
    val painter = rememberAsyncImagePainter(request)
    val state = painter.state
    Column {
        androidx.compose.foundation.Image(painter = painter, contentDescription = alt.ifBlank { null },
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth()
                .then(if (state is AsyncImagePainter.State.Success) Modifier else Modifier.height(180.dp))
                .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(enabled = state is AsyncImagePainter.State.Success && ctx.onImageClick != null) {
                    val bmp = ((state as? AsyncImagePainter.State.Success)?.result?.drawable as? BitmapDrawable)?.bitmap
                    if (bmp != null) ctx.onImageClick?.invoke(bmp)
                })
        if (state is AsyncImagePainter.State.Error) Text("🖼 ${alt.ifBlank { image.destination }}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

private fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }

@Composable
private fun RenderBlocks(parent: Node, tight: Boolean, ctx: MdCtx = MdCtx()) {
    Column(verticalArrangement = Arrangement.spacedBy(if (tight) 2.dp else 8.dp)) {
        for (child in parent.children()) RenderBlock(child, ctx)
    }
}

@Composable
private fun RenderBlock(node: Node, ctx: MdCtx = MdCtx()) {
    when (node) {
        is Heading -> {
            val style = when (node.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                3 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            }
            Text(
                rememberInline(node),
                style = style.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        is Paragraph -> ParagraphView(node, ctx)

        is FencedCodeBlock -> CodeBlockView(node.literal.trimEnd('\n'))
        is IndentedCodeBlock -> CodeBlockView(node.literal.trimEnd('\n'))

        is BulletList -> ListView(node, ordered = false, start = 1, ctx = ctx)
        is OrderedList -> ListView(node, ordered = true, start = node.markerStartNumber ?: 1, ctx = ctx)

        is BlockQuote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            )
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalContentColor provides LocalContentColor.current.copy(alpha = 0.8f),
                ) { RenderBlocks(node, tight = false, ctx = ctx) }
            }
        }

        is ThematicBreak -> Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )

        is TableBlock -> TableView(node)

        is HtmlBlock -> Text(
            node.literal.trimEnd('\n'),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        )

        else -> Unit
    }
}

@Composable
private fun ParagraphView(node: Paragraph, ctx: MdCtx) {
    val topImages = node.children().toList().filterIsInstance<Image>()
    if (topImages.isEmpty()) { Text(rememberInline(node), style = MaterialTheme.typography.bodyLarge); return }
    // Split at top-level images so they render in place, mid-paragraph included.
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val segment = mutableListOf<Node>()
        for (child in node.children()) {
            if (child is Image) {
                if (segment.isNotEmpty()) { Text(rememberInlineNodes(segment.toList()), style = MaterialTheme.typography.bodyLarge); segment.clear() }
                MarkdownImage(child, ctx)
            } else segment.add(child)
        }
        if (segment.isNotEmpty()) Text(rememberInlineNodes(segment.toList()), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ListView(list: ListBlock, ordered: Boolean, start: Int, ctx: MdCtx = MdCtx()) {
    val tight = list.isTight
    Column(verticalArrangement = Arrangement.spacedBy(if (tight) 2.dp else 6.dp)) {
        var index = start
        for (item in list.children()) {
            val first = item.firstChild
            val isTask = first is TaskListItemMarker || first?.firstChild is TaskListItemMarker
            val marker = when {
                isTask -> "" // the checkbox glyph is rendered inline with the text
                ordered -> "$index."
                else -> "•"
            }
            Row {
                Text(
                    marker,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.width(if (ordered) 30.dp else if (isTask) 0.dp else 20.dp),
                )
                Box(Modifier.weight(1f)) { RenderBlocks(item, tight, ctx) }
            }
            index++
        }
    }
}

@Composable
private fun TableView(table: TableBlock) {
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val linkColor = MaterialTheme.colorScheme.primary
    val rows = remember(table, codeBg, linkColor) {
        val out = mutableListOf<List<TableCellData>>()
        for (section in table.children()) {
            for (row in section.children()) {
                out.add(
                    row.children().filterIsInstance<TableCell>().map { cell ->
                        TableCellData(
                            text = buildAnnotatedString { appendInlines(cell, codeBg, linkColor) },
                            header = cell.isHeader,
                            align = when (cell.alignment) {
                                TableCell.Alignment.CENTER -> TextAlign.Center
                                TableCell.Alignment.RIGHT -> TextAlign.End
                                else -> TextAlign.Start
                            },
                        )
                    }.toList()
                )
            }
        }
        out
    }
    val columnCount = rows.maxOfOrNull { it.size } ?: return
    // Approximate each column's width from its longest cell so wide tables scroll sideways.
    val widths: List<Dp> = List(columnCount) { c ->
        val longest = rows.maxOf { r ->
            r.getOrNull(c)?.text?.text?.lines()?.maxOf { it.length } ?: 0
        }
        (longest * 8 + 24).coerceIn(72, 260).dp
    }
    val shape = RoundedCornerShape(8.dp)
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, borderColor, shape)
            .horizontalScroll(rememberScrollState()),
    ) {
        Column {
            rows.forEachIndexed { r, cells ->
                val isHeader = cells.firstOrNull()?.header == true
                Row(
                    Modifier.background(
                        if (isHeader) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent
                    )
                ) {
                    for (c in 0 until columnCount) {
                        val cell = cells.getOrNull(c)
                        Text(
                            cell?.text ?: AnnotatedString(""),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isHeader) FontWeight.SemiBold else null,
                            textAlign = cell?.align ?: TextAlign.Start,
                            modifier = Modifier
                                .width(widths[c])
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
                if (r < rows.lastIndex) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(borderColor))
                }
            }
        }
    }
}

private data class TableCellData(val text: AnnotatedString, val header: Boolean, val align: TextAlign)

@Composable
private fun CodeBlockView(code: String) {
    val scrollState = rememberScrollState()
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            code,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
            ),
            modifier = Modifier.horizontalScroll(scrollState),
        )
    }
}

@Composable
private fun rememberInline(parent: Node): AnnotatedString {
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val linkColor = MaterialTheme.colorScheme.primary
    return remember(parent, codeBg, linkColor) {
        buildAnnotatedString { appendInlines(parent, codeBg, linkColor) }
    }
}

@Composable
private fun rememberInlineNodes(nodes: List<Node>): AnnotatedString {
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val linkColor = MaterialTheme.colorScheme.primary
    return remember(nodes, codeBg, linkColor) {
        buildAnnotatedString { nodes.forEach { appendInline(it, codeBg, linkColor) } }
    }
}

private fun AnnotatedString.Builder.appendInlines(parent: Node, codeBg: Color, linkColor: Color) {
    for (child in parent.children()) appendInline(child, codeBg, linkColor)
}

private fun AnnotatedString.Builder.appendInline(node: Node, codeBg: Color, linkColor: Color) {
    when (node) {
        is MdText -> append(node.literal)
        is Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
            append(node.literal)
        }
        is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
            appendInlines(node, codeBg, linkColor)
        }
        is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            appendInlines(node, codeBg, linkColor)
        }
        is Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
            appendInlines(node, codeBg, linkColor)
        }
        is SoftLineBreak, is HardLineBreak -> append('\n')
        is Link -> withLink(linkAnnotation(node.destination, linkColor)) {
            appendInlines(node, codeBg, linkColor)
        }
        is Image -> withLink(linkAnnotation(node.destination, linkColor)) {
            append("🖼 ")
            appendInlines(node, codeBg, linkColor)
        }
        is HtmlInline -> append(node.literal)
        is TaskListItemMarker -> append(if (node.isChecked) "☑ " else "☐ ")
        else -> appendInlines(node, codeBg, linkColor)
    }
}

private fun linkAnnotation(url: String, color: Color) = LinkAnnotation.Url(
    url,
    TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline)),
)
