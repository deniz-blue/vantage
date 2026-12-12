package blue.deniz.vantage.core

import blue.deniz.vantage.core.MarkdownBlock.BulletList
import blue.deniz.vantage.core.MarkdownBlock.Code
import blue.deniz.vantage.core.MarkdownBlock.Heading
import blue.deniz.vantage.core.MarkdownBlock.Paragraph
import blue.deniz.vantage.core.MarkdownBlock.Quote
import blue.deniz.vantage.core.MarkdownBlock.Subtext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DiscordMarkdownTest {
    private fun discord(text: String) = Markdown.parse(text, "discord")

    private fun spans(text: String) = (discord(text).single() as Paragraph).spans

    private fun plain(text: String) = MarkdownSpan(text)

    private val hello = MarkdownEmbed.Emoji("hello", "1550491800844636291", animated = false)

    @Test
    fun onlyTheExactFlavorNameSwitchesTheRules() {
        assertEquals(Markdown.parse("a __c__"), Markdown.parse("a __c__", null))
        assertEquals(Markdown.parse("a __c__"), Markdown.parse("a __c__", "github"))
        assertEquals(Markdown.parse("a __c__"), Markdown.parse("a __c__", "Discord"))
        assertEquals(listOf(Paragraph(listOf(plain("a "), MarkdownSpan("c", bold = true)))), Markdown.parse("a __c__", "github"))
    }

    @Test
    fun aSingleNewlineIsALineBreak() {
        assertEquals(listOf(plain("a\nb")), spans("a\nb"))
    }

    @Test
    fun doubleUnderscoreUnderlinesAndDoubleAsteriskBolds() {
        assertEquals(listOf(MarkdownSpan("x", underline = true)), spans("__x__"))
        assertEquals(listOf(MarkdownSpan("x", bold = true)), spans("**x**"))
        assertEquals(listOf(MarkdownSpan("x", underline = true, italic = true)), spans("__*x*__"))
        assertEquals(
            listOf(MarkdownSpan("a", italic = true), plain(" "), MarkdownSpan("b", italic = true), plain(" "), MarkdownSpan("c", strikethrough = true)),
            spans("*a* _b_ ~~c~~"),
        )
    }

    @Test
    fun aSpoilerWrapsEverythingBetweenTheMarks() {
        assertEquals(listOf(plain("a "), MarkdownSpan("secret", spoiler = 0), plain(" b")), spans("a ||secret|| b"))
        assertEquals(listOf(MarkdownSpan("x", bold = true, spoiler = 0)), spans("||**x**||"))
        assertEquals(listOf(MarkdownSpan("a", spoiler = 0), plain(" "), MarkdownSpan("b", spoiler = 1)), spans("||a|| ||b||"))
    }

    @Test
    fun unmatchedEmptyAndEscapedSpoilerMarksStayText() {
        assertEquals(listOf(plain("a || b")), spans("a || b"))
        assertEquals(listOf(plain("||||")), spans("||||"))
        assertEquals(listOf(plain("||x||")), spans("\\|\\|x\\|\\|"))
        assertEquals(listOf(plain("||x||").copy(code = true)), spans("`||x||`"))
    }

    @Test
    fun marksAreNotPairedAcrossFormatting() {
        assertEquals(listOf(MarkdownSpan("a ||b", bold = true), plain(" c||")), spans("**a ||b** c||"))
    }

    @Test
    fun aDashHashLineIsSubtext() {
        assertEquals(listOf(Subtext(listOf(plain("fine print")))), discord("-# fine print"))
        assertEquals(listOf(Paragraph(listOf(plain("hello"))), Subtext(listOf(plain("small")))), discord("hello\n-# small"))
        assertEquals(listOf(plain("-#x")), spans("-#x"))
    }

    @Test
    fun headingsStopAtLevelThree() {
        assertEquals(
            listOf(Heading(1, listOf(plain("a"))), Heading(2, listOf(plain("b"))), Heading(3, listOf(plain("c")))),
            discord("# a\n## b\n### c"),
        )
        assertEquals(listOf(plain("#### a")), spans("#### a"))
        assertEquals(listOf(plain("#a")), spans("#a"))
    }

    @Test
    fun setextUnderlinesRulesAndTablesAreText() {
        assertEquals(listOf(plain("a\n===")), spans("a\n==="))
        assertEquals(listOf(plain("a\n---")), spans("a\n---"))
        assertEquals(listOf(plain("---")), spans("---"))
        assertEquals(listOf(plain("| a | b |\n|---|---|\n| 1 | 2 |")), spans("| a | b |\n|---|---|\n| 1 | 2 |"))
    }

    @Test
    fun indentedTextIsNotCode() {
        assertEquals(listOf(plain("a")), spans("    a"))
    }

    @Test
    fun quotesTakeOnlyLinesStartingWithGreaterThanAndASpace() {
        assertEquals(listOf(Quote(listOf(Paragraph(listOf(plain("a"))))), Paragraph(listOf(plain("b")))), discord("> a\nb"))
        assertEquals(listOf(Quote(listOf(Paragraph(listOf(plain("a\nb")))))), discord("> a\n> b"))
        assertEquals(listOf(Paragraph(listOf(plain("a"))), Quote(listOf(Paragraph(listOf(plain("b")))))), discord("a\n> b"))
        assertEquals(listOf(plain(">a")), spans(">a"))
    }

    @Test
    fun threeGreaterThansQuoteEverythingAfter() {
        assertEquals(
            listOf(Quote(listOf(Paragraph(listOf(plain("a\nb"))), Paragraph(listOf(plain("c")))))),
            discord(">>> a\nb\n\nc"),
        )
    }

    @Test
    fun maskedLinksAndCode() {
        assertEquals(listOf(MarkdownSpan("x", link = "https://example.com")), spans("[x](https://example.com)"))
        assertEquals(listOf(MarkdownSpan("a *b*", code = true)), spans("`a *b*`"))
        assertEquals(listOf(Code("let a = 1;\nlet b = 2;")), discord("```js\nlet a = 1;\nlet b = 2;\n```"))
        assertEquals(listOf(Code("open")), discord("```\nopen"))
    }

    @Test
    fun imagesAreNotDrawn() {
        val spans = spans("![a](https://example.com/a.png)")
        assertEquals(listOf(plain("!"), MarkdownSpan("a", link = "https://example.com/a.png")), spans)
    }

    @Test
    fun listsStay() {
        assertEquals(
            listOf(BulletList(listOf(MarkdownListItem(listOf(Paragraph(listOf(plain("a"))))), MarkdownListItem(listOf(Paragraph(listOf(plain("b")))))))),
            discord("- a\n- b"),
        )
    }

    @Test
    fun rawHtmlStaysText() {
        assertEquals("<b onclick=\"x\">a</b>", spans("<b onclick=\"x\">a</b>").joinToString("") { it.text })
    }

    @Test
    fun customEmojiBecomesAnEmbedWithItsNameAsTheFallback() {
        assertEquals(
            listOf(plain("hi "), MarkdownSpan(":hello:", embed = hello)),
            spans("hi <:hello:1550491800844636291>"),
        )
        assertEquals("https://cdn.discordapp.com/emojis/1550491800844636291.webp?size=48", hello.url)
        val animated = spans("<a:party_parrot:123456789012345678>").single().embed as MarkdownEmbed.Emoji
        assertTrue(animated.animated)
        assertEquals("https://cdn.discordapp.com/emojis/123456789012345678.webp?size=48&animated=true", animated.url)
    }

    @Test
    fun neighbouringEmojiDoNotMerge() {
        assertEquals(2, spans("<:hello:1550491800844636291><:hello:1550491800844636291>").size)
    }

    @Test
    fun malformedEmojiStayText() {
        assertEquals(listOf(plain("<:a:123>")), spans("<:a:123>"))
        assertEquals(listOf(plain("<:two words:123>")), spans("<:two words:123>"))
        assertEquals(listOf(plain("<:ok:abc>")), spans("<:ok:abc>"))
    }

    @Test
    fun timestampsKeepTheirSecondsAndStyle() {
        assertEquals(MarkdownEmbed.Time(1798902000, 'f'), spans("<t:1798902000>").single().embed)
        for (style in "tTdDfFR") assertEquals(MarkdownEmbed.Time(1798902000, style), spans("<t:1798902000:$style>").single().embed)
        assertEquals("2 January 2027 at 15:00 UTC", spans("<t:1798902000>").single().text)
        assertEquals(listOf(plain("<t:1798902000:x>")), spans("<t:1798902000:x>"))
        assertEquals(listOf(plain("<t:99999999999999>")), spans("<t:99999999999999>"))
    }

    @Test
    fun mentionsBecomeChips() {
        for ((source, label) in listOf("<@123456789012345678>" to "@user", "<@!123456789012345678>" to "@user", "<@&123456789012345678>" to "@role", "<#123456789012345678>" to "#channel")) {
            val span = spans(source).single()
            assertEquals(MarkdownEmbed.Mention(label), span.embed, source)
            assertEquals(label, span.text)
        }
        assertEquals(listOf(plain("<@abc>")), spans("<@abc>"))
    }

    @Test
    fun anEmbedInsideASpoilerIsHiddenWithIt() {
        val inside = spans("||<:hello:1550491800844636291>||").single()
        assertEquals(0, inside.spoiler)
        assertNotNull(inside.embed)
    }

    private val resolved = DiscordResolved(
        users = mapOf(
            "1" to DiscordUser(username = "mon", globalName = "Mon", nick = "Mon (host)"),
            "2" to DiscordUser(username = "plain", globalName = "Plain Name"),
            "3" to DiscordUser(username = "only_username"),
            "4" to DiscordUser(),
        ),
        roles = mapOf("10" to DiscordRole("Helpers", 0x1ABC9C), "11" to DiscordRole("No colour")),
        channels = mapOf("20" to DiscordChannel("general")),
    )

    private fun mentionIn(text: String) = (Markdown.parse(text, "discord", resolved).single() as Paragraph).spans.single()

    @Test
    fun userMentionsReadNickThenGlobalNameThenUsername() {
        assertEquals(MarkdownEmbed.Mention("@Mon (host)"), mentionIn("<@1>").embed)
        assertEquals(MarkdownEmbed.Mention("@Mon (host)"), mentionIn("<@!1>").embed)
        assertEquals(MarkdownEmbed.Mention("@Plain Name"), mentionIn("<@2>").embed)
        assertEquals(MarkdownEmbed.Mention("@only_username"), mentionIn("<@3>").embed)
    }

    @Test
    fun roleMentionsCarryTheRoleColour() {
        assertEquals(MarkdownEmbed.Mention("@Helpers", 0x1ABC9C), mentionIn("<@&10>").embed)
        assertEquals(MarkdownEmbed.Mention("@No colour"), mentionIn("<@&11>").embed)
    }

    @Test
    fun channelMentionsReadTheChannelName() {
        assertEquals(MarkdownEmbed.Mention("#general"), mentionIn("<#20>").embed)
    }

    @Test
    fun mentionsMissingFromResolvedKeepTheGenericLabels() {
        assertEquals(MarkdownEmbed.Mention("@user"), mentionIn("<@4>").embed)
        assertEquals(MarkdownEmbed.Mention("@user"), mentionIn("<@99>").embed)
        assertEquals(MarkdownEmbed.Mention("@role"), mentionIn("<@&99>").embed)
        assertEquals(MarkdownEmbed.Mention("#channel"), mentionIn("<#99>").embed)
        assertEquals(MarkdownEmbed.Mention("@user"), (Markdown.parse("<@1>", "discord").single() as Paragraph).spans.single().embed)
    }
}
