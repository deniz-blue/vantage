package blue.deniz.vantage.core

private val RIGHT_TO_LEFT_RANGES = listOf(
    0x0590..0x08FF,
    0xFB1D..0xFDFF,
    0xFE70..0xFEFF,
)

fun String.startsRightToLeft(): Boolean = firstOrNull(Char::isLetter)?.code?.let { code -> RIGHT_TO_LEFT_RANGES.any { code in it } } ?: false

fun MarkdownBlock.startsRightToLeft(): Boolean = plainText().startsRightToLeft()

private fun List<MarkdownSpan>.plainText() = joinToString("") { it.text }

private fun MarkdownBlock.plainText(): String = when (this) {
    is MarkdownBlock.Paragraph -> spans.plainText()
    is MarkdownBlock.Heading -> spans.plainText()
    is MarkdownBlock.Subtext -> spans.plainText()
    is MarkdownBlock.BulletList -> items.joinToString("\n") { item -> item.blocks.joinToString("\n") { it.plainText() } }
    is MarkdownBlock.NumberedList -> items.joinToString("\n") { item -> item.blocks.joinToString("\n") { it.plainText() } }
    is MarkdownBlock.Quote -> blocks.joinToString("\n") { it.plainText() }
    is MarkdownBlock.Code -> text
    is MarkdownBlock.Table -> header.joinToString(" ") { it.plainText() }
    MarkdownBlock.Rule -> ""
}
