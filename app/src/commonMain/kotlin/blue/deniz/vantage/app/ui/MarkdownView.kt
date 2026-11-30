package blue.deniz.vantage.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.core.MarkdownBlock
import blue.deniz.vantage.core.MarkdownListItem
import blue.deniz.vantage.core.MarkdownSpan
import blue.deniz.vantage.core.TableColumnWidths
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.IconSize
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.ui.Spacing

private val QUOTE_BAR_WIDTH = 3.dp
private val LIST_MARKER_WIDTH = 24.dp
private val CHECK_BOX_TOP_PADDING = 3.dp
private val TABLE_CELL_HORIZONTAL_PADDING = 12.dp
private val TABLE_LINE_WIDTH = 1.dp
private val TABLE_WIDEST_SCROLLED_COLUMN = 240.dp
private val SPACE_AFTER_NUMBER = Regex("(?<=\\d) (?=\\S)")

private class MarkdownLinkActions(
    val onClick: (url: String, text: String) -> Unit,
    val onLongPress: ((url: String, text: String) -> Unit)?,
)

@Composable
fun MarkdownView(
    blocks: List<MarkdownBlock>,
    onLinkClick: (url: String, text: String) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onLinkLongPress: ((url: String, text: String) -> Unit)? = null,
) {
    val links = remember(onLinkClick, onLinkLongPress) { MarkdownLinkActions(onLinkClick, onLinkLongPress) }
    MarkdownBlocks(blocks, links, modifier, color)
}

@Composable
private fun MarkdownBlocks(blocks: List<MarkdownBlock>, links: MarkdownLinkActions, modifier: Modifier, color: Color) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        for (block in blocks) MarkdownBlockView(block, links, color)
    }
}

@Composable
private fun MarkdownBlockView(block: MarkdownBlock, links: MarkdownLinkActions, color: Color) {
    val typography = MaterialTheme.typography
    when (block) {
        is MarkdownBlock.Paragraph -> SpansText(block.spans, links, typography.bodyLarge, color)
        is MarkdownBlock.Heading -> SpansText(
            block.spans,
            links,
            when (block.level) {
                1 -> typography.titleLarge
                2 -> typography.titleMedium
                else -> typography.titleSmall
            },
            MaterialTheme.colorScheme.onSurface,
            Modifier.padding(top = Spacing.xs),
        )
        is MarkdownBlock.BulletList -> ListItems(block.items, links, color) { _, item ->
            when (item.checked) {
                null -> ListMarkerText("•", color)
                else -> Icon(
                    if (item.checked == true) AppIcons.CheckBox else AppIcons.CheckBoxBlank,
                    Modifier.padding(top = CHECK_BOX_TOP_PADDING),
                    size = IconSize.sm,
                    tint = color,
                )
            }
        }
        is MarkdownBlock.NumberedList -> ListItems(block.items, links, color) { index, _ -> ListMarkerText("${block.start + index}.", color) }
        is MarkdownBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(QUOTE_BAR_WIDTH).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
            MarkdownBlocks(block.blocks, links, Modifier.padding(start = Spacing.md), color)
        }
        is MarkdownBlock.Code -> Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.sm))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .horizontalScroll(rememberScrollState())
                .padding(Spacing.sm),
        ) {
            MaterialText(block.text, color = MaterialTheme.colorScheme.onSurface, fontFamily = FontFamily.Monospace, style = typography.bodyMedium)
        }
        is MarkdownBlock.Table -> TableView(block, links, color)
        MarkdownBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = Spacing.xs))
    }
}

@Composable
private fun ListItems(
    items: List<MarkdownListItem>,
    links: MarkdownLinkActions,
    color: Color,
    marker: @Composable (index: Int, item: MarkdownListItem) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        items.forEachIndexed { index, item ->
            Row {
                Box(Modifier.widthIn(min = LIST_MARKER_WIDTH)) { marker(index, item) }
                MarkdownBlocks(item.blocks, links, Modifier.weight(1f), color)
            }
        }
    }
}

@Composable
private fun ListMarkerText(text: String, color: Color) {
    MaterialText(text, color = color, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun TableView(table: MarkdownBlock.Table, links: MarkdownLinkActions, color: Color) {
    val columnCount = table.header.size
    if (columnCount == 0) return
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radius.md)
    val headerStyle = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum")
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fitWidth = constraints.maxWidth
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            TableLayout(
                columnCount,
                fitWidth,
                Modifier.clip(shape).border(TABLE_LINE_WIDTH, colors.outlineVariant, shape),
            ) {
                (listOf(table.header) + table.rows).forEachIndexed { rowIndex, cells ->
                    val header = rowIndex == 0
                    cells.forEachIndexed { columnIndex, cell ->
                        TableCell(
                            cell,
                            links,
                            style = if (header) headerStyle else bodyStyle,
                            color = if (header) colors.onSurface else color,
                            background = if (header) colors.surfaceContainerHigh else Color.Transparent,
                            line = colors.outlineVariant,
                            lineAbove = rowIndex > 0,
                            lineBefore = columnIndex > 0,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCell(
    spans: List<MarkdownSpan>,
    links: MarkdownLinkActions,
    style: TextStyle,
    color: Color,
    background: Color,
    line: Color,
    lineAbove: Boolean,
    lineBefore: Boolean,
) {
    Box(
        Modifier
            .background(background)
            .drawBehind {
                val width = TABLE_LINE_WIDTH.toPx()
                if (lineAbove) drawLine(line, Offset(0f, width / 2), Offset(size.width, width / 2), width)
                if (lineBefore) {
                    val x = if (layoutDirection == LayoutDirection.Ltr) width / 2 else size.width - width / 2
                    drawLine(line, Offset(x, 0f), Offset(x, size.height), width)
                }
            }
            .padding(horizontal = TABLE_CELL_HORIZONTAL_PADDING, vertical = Spacing.sm),
    ) {
        val unbrokenSpans = remember(spans) { spans.map { it.copy(text = it.text.replace(SPACE_AFTER_NUMBER, "\u00A0")) } }
        SpansText(unbrokenSpans, links, style, color)
    }
}

@Composable
private fun TableLayout(columnCount: Int, fitWidth: Int, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, _ ->
        val rowCount = measurables.size / columnCount
        fun cell(row: Int, column: Int) = measurables[row * columnCount + column]
        val widest = List(columnCount) { column -> (0 until rowCount).maxOf { cell(it, column).maxIntrinsicWidth(Constraints.Infinity) } }
        val narrowest = List(columnCount) { column -> (0 until rowCount).maxOf { cell(it, column).minIntrinsicWidth(Constraints.Infinity) } }
        val widths = TableColumnWidths.fit(widest, narrowest, fitWidth, TABLE_WIDEST_SCROLLED_COLUMN.roundToPx())
        val heights = List(rowCount) { row -> (0 until columnCount).maxOf { column -> cell(row, column).maxIntrinsicHeight(widths[column]) } }
        val placeables = measurables.mapIndexed { index, measurable ->
            measurable.measure(Constraints.fixed(widths[index % columnCount], heights[index / columnCount]))
        }
        layout(widths.sum(), heights.sum()) {
            var y = 0
            for (row in 0 until rowCount) {
                var x = 0
                for (column in 0 until columnCount) {
                    placeables[row * columnCount + column].placeRelative(x, y)
                    x += widths[column]
                }
                y += heights[row]
            }
        }
    }
}

@Composable
private fun SpansText(spans: List<MarkdownSpan>, links: MarkdownLinkActions, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val linkStyle = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHigh
    val text = remember(spans, linkStyle, codeBackground, links) { annotatedSpans(spans, linkStyle, codeBackground, links.onClick) }
    val onLongPress = links.onLongPress
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val haptics = LocalHapticFeedback.current
    val longPress = if (onLongPress != null && text.hasLinkAnnotations(0, text.length)) {
        Modifier.pointerInput(text, onLongPress) {
            detectLinkLongPress(text, { layout }) { url, linkText ->
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongPress(url, linkText)
            }
        }
    } else Modifier
    MaterialText(text, modifier.then(longPress), color = color, style = style, onTextLayout = { layout = it })
}

private suspend fun PointerInputScope.detectLinkLongPress(
    text: AnnotatedString,
    layout: () -> TextLayoutResult?,
    onLongPress: (url: String, text: String) -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val link = layout()?.linkAt(text, down.position) ?: return@awaitEachGesture
        val url = (link.item as? LinkAnnotation.Clickable)?.tag ?: return@awaitEachGesture
        val endedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitReleaseOrSlop(down) }
        if (endedEarly != null) return@awaitEachGesture
        onLongPress(url, text.substring(link.start, link.end))
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

private suspend fun AwaitPointerEventScope.awaitReleaseOrSlop(down: PointerInputChange) {
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return
        if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) return
    }
}

private fun TextLayoutResult.linkAt(text: AnnotatedString, position: Offset): AnnotatedString.Range<LinkAnnotation>? {
    val offset = getOffsetForPosition(position)
    val char = listOf(offset, offset - 1).firstOrNull { it in text.indices && getBoundingBox(it).contains(position) } ?: return null
    return text.getLinkAnnotations(char, char + 1).firstOrNull()
}

private fun annotatedSpans(
    spans: List<MarkdownSpan>,
    linkStyle: TextLinkStyles,
    codeBackground: Color,
    onLinkClick: (url: String, text: String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    fun appendStyled(span: MarkdownSpan) {
        val style = SpanStyle(
            fontWeight = FontWeight.Bold.takeIf { span.bold },
            fontStyle = FontStyle.Italic.takeIf { span.italic },
            fontFamily = FontFamily.Monospace.takeIf { span.code },
            background = if (span.code) codeBackground else Color.Unspecified,
            textDecoration = TextDecoration.LineThrough.takeIf { span.strikethrough },
        )
        withStyle(style) { append(span.text) }
    }
    var start = 0
    while (start < spans.size) {
        val link = spans[start].link
        var end = start + 1
        if (link != null) while (end < spans.size && spans[end].link == link) end++
        val run = spans.subList(start, end)
        if (link == null) {
            appendStyled(run.single())
        } else {
            val linkText = run.joinToString("") { it.text }
            withLink(LinkAnnotation.Clickable(link, linkStyle) { onLinkClick(link, linkText) }) { run.forEach(::appendStyled) }
        }
        start = end
    }
}

