package blue.deniz.vantage.core

private val HEADING = Regex("(#{1,3}) +(.+)")
private val BULLET = Regex("[-*] +(.+)")
private val NUMBERED = Regex("(\\d{1,9})[.)] +(.+)")

internal object DiscordMarkdown {
    fun parse(text: String, resolved: DiscordResolved?): List<MarkdownBlock> =
        DiscordBlockParser(resolved).blocks(text.replace("\r\n", "\n").split('\n'))
}

private class DiscordBlockParser(private val resolved: DiscordResolved?) {
    fun blocks(lines: List<String>): List<MarkdownBlock> {
        val blocks = mutableListOf<MarkdownBlock>()
        var index = 0
        while (index < lines.size) {
            val line = lines[index].trimStart()
            index = when {
                line.isBlank() -> index + 1
                else -> blockAt(lines, index, blocks)
            }
        }
        return blocks
    }

    private fun blockAt(lines: List<String>, start: Int, into: MutableList<MarkdownBlock>): Int {
        val line = lines[start].trimStart()
        return when {
            opensFence(line) -> fence(lines, start, into)
            line.startsWith(">>> ") -> {
                into += MarkdownBlock.Quote(blocks(listOf(line.removePrefix(">>> ")) + lines.drop(start + 1)))
                lines.size
            }
            line.startsWith("> ") -> quote(lines, start, into)
            line.startsWith("-# ") -> {
                into += MarkdownBlock.Subtext(inline(line.removePrefix("-# ").trim()))
                start + 1
            }
            HEADING.matches(line) -> {
                val (hashes, content) = HEADING.matchEntire(line)!!.destructured
                into += MarkdownBlock.Heading(hashes.length, inline(content.trim()))
                start + 1
            }
            BULLET.matches(line) || NUMBERED.matches(line) -> list(lines, start, into)
            else -> paragraph(lines, start, into)
        }
    }

    private fun opensFence(line: String) = line.startsWith("```") && '`' !in line.drop(3)

    private fun fence(lines: List<String>, start: Int, into: MutableList<MarkdownBlock>): Int {
        val closing = (start + 1 until lines.size).firstOrNull { lines[it].trim().startsWith("```") }
        into += MarkdownBlock.Code(lines.subList(start + 1, closing ?: lines.size).joinToString("\n"))
        return (closing ?: lines.size - 1) + 1
    }

    private fun quote(lines: List<String>, start: Int, into: MutableList<MarkdownBlock>): Int {
        val end = (start until lines.size).firstOrNull { !lines[it].trimStart().startsWith("> ") } ?: lines.size
        into += MarkdownBlock.Quote(blocks(lines.subList(start, end).map { it.trimStart().removePrefix("> ") }))
        return end
    }

    private fun list(lines: List<String>, start: Int, into: MutableList<MarkdownBlock>): Int {
        val numbered = NUMBERED.matches(lines[start].trimStart())
        val marker = if (numbered) NUMBERED else BULLET
        val matches = lines.drop(start).map { marker.matchEntire(it.trimStart()) }.takeWhile { it != null }.filterNotNull()
        val items = matches.map { MarkdownListItem(listOf(MarkdownBlock.Paragraph(inline(it.groupValues.last().trim())))) }
        into += if (numbered) MarkdownBlock.NumberedList(matches.first().groupValues[1].toInt(), items) else MarkdownBlock.BulletList(items)
        return start + matches.size
    }

    private fun paragraph(lines: List<String>, start: Int, into: MutableList<MarkdownBlock>): Int {
        val end = (start + 1 until lines.size).firstOrNull { interrupts(lines[it].trimStart()) } ?: lines.size
        val text = lines.subList(start, end).map { it.trim() }
        into += MarkdownBlock.Paragraph(inlineLines(text))
        return end
    }

    private fun interrupts(line: String) = line.isBlank() || opensFence(line) || line.startsWith("> ") || line.startsWith(">>> ") ||
        line.startsWith("-# ") || HEADING.matches(line) || BULLET.matches(line) || NUMBERED.matchEntire(line)?.groupValues?.get(1) == "1"

    private fun inline(text: String): List<MarkdownSpan> = inlineLines(listOf(text))

    private fun inlineLines(lines: List<String>): List<MarkdownSpan> {
        val whole = (Markdown.parseWithParser(lines.joinToString("\n"), discord = true).singleOrNull() as? MarkdownBlock.Paragraph)?.spans
        val spans = whole ?: lines.flatMapIndexed { index, line ->
            val parsed = (Markdown.parseWithParser(line, discord = true).singleOrNull() as? MarkdownBlock.Paragraph)?.spans ?: listOf(MarkdownSpan(line))
            if (index == 0) parsed else listOf(MarkdownSpan("\n")) + parsed
        }
        return DiscordInline.decorate(spans, resolved)
    }
}
