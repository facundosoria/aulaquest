package ar.edu.utn.frc.tup.p4.community.posts.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MarkdownExcerptTest {

    @Test
    @DisplayName("Strips ATX headings")
    void stripsAtxHeadings() {
        assertEquals("Titulo", MarkdownExcerpt.of("# Titulo"));
        assertEquals("Titulo", MarkdownExcerpt.of("## Titulo"));
        assertEquals("Titulo", MarkdownExcerpt.of("### Titulo"));
        assertEquals("Subtitulo largo", MarkdownExcerpt.of("#### Subtitulo largo"));
        assertEquals("Nivel cinco", MarkdownExcerpt.of("##### Nivel cinco"));
        assertEquals("Nivel seis", MarkdownExcerpt.of("###### Nivel seis"));
    }

    @Test
    @DisplayName("Strips bold, italic, strikethrough")
    void stripsEmphasis() {
        assertEquals("negrita", MarkdownExcerpt.of("**negrita**"));
        assertEquals("negrita", MarkdownExcerpt.of("__negrita__"));
        assertEquals("cursiva", MarkdownExcerpt.of("*cursiva*"));
        assertEquals("cursiva", MarkdownExcerpt.of("_cursiva_"));
        assertEquals("tachado", MarkdownExcerpt.of("~~tachado~~"));
    }

    @Test
    @DisplayName("Keeps inline code text without backticks")
    void keepsInlineCodeText() {
        assertEquals("texto codigo texto", MarkdownExcerpt.of("texto `codigo` texto"));
        assertEquals("NullPointerException", MarkdownExcerpt.of("`NullPointerException`"));
    }

    @Test
    @DisplayName("Drops fenced code blocks completely")
    void dropsFencedCodeBlocks() {
        assertEquals("Antes Después", MarkdownExcerpt.of("Antes\n```java\npublic void foo() {}\n```\nDespués"));
        assertEquals("Antes Después", MarkdownExcerpt.of("Antes\n~~~sql\nSELECT * FROM x;\n~~~\nDespués"));
    }

    @Test
    @DisplayName("Drops images completely")
    void dropsImagesCompletely() {
        assertEquals("Texto más texto", MarkdownExcerpt.of("Texto ![alt](image.png) más texto"));
        assertEquals("Texto", MarkdownExcerpt.of("Texto ![alt](image.png)"));
    }

    @Test
    @DisplayName("Keeps link text without URL")
    void keepsLinkTextWithoutUrl() {
        assertEquals("enlace", MarkdownExcerpt.of("[enlace](https://example.com)"));
        assertEquals("ver enlace aquí", MarkdownExcerpt.of("ver [enlace](https://example.com) aquí"));
    }

    @Test
    @DisplayName("Strips blockquotes")
    void stripsBlockquotes() {
        assertEquals("cita", MarkdownExcerpt.of("> cita"));
        assertEquals("cita aqui", MarkdownExcerpt.of("> cita aqui"));
    }

    @Test
    @DisplayName("Strips unordered and ordered list markers")
    void stripsListMarkers() {
        assertEquals("item1 item2 item3", MarkdownExcerpt.of("- item1\n* item2\n+ item3"));
        assertEquals("primero segundo tercero", MarkdownExcerpt.of("1. primero\n2. segundo\n3. tercero"));
    }

    @Test
    @DisplayName("Handles tables")
    void handlesTables() {
        assertEquals("a b c d", MarkdownExcerpt.of("| a | b |\n| --- | --- |\n| c | d |"));
        assertEquals("col1 col2", MarkdownExcerpt.of("| col1 | col2 |\n| :-- | --: |"));
    }

    @Test
    @DisplayName("Collapses whitespace and line breaks")
    void collapsesWhitespace() {
        assertEquals("hola mundo con espacios", MarkdownExcerpt.of("hola\n\n\nmundo   con\t\tespacios"));
        assertEquals("a b", MarkdownExcerpt.of("a\r\n\r\nb"));
    }

    @Test
    @DisplayName("Short text without ellipsis")
    void shortTextWithoutEllipsis() {
        assertEquals("Texto corto", MarkdownExcerpt.of("Texto corto"));
        assertEquals("abc", MarkdownExcerpt.of("abc"));
    }

    @Test
    @DisplayName("Truncates at word boundary with ellipsis")
    void truncatesAtWordBoundary() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            sb.append("palabra").append(' ');
        }
        String markdown = sb.toString().trim();
        String result = MarkdownExcerpt.of(markdown);
        assertNotNull(result);
        assertTrue(result.endsWith("\u2026"));
        assertTrue(result.length() <= MarkdownExcerpt.MAX_LENGTH + 1);
        String withoutEllipsis = result.substring(0, result.length() - 1);
        assertTrue(!withoutEllipsis.endsWith("palabr"));
    }

    @Test
    @DisplayName("Truncates at limit when no space before limit")
    void truncatesWithoutSpaceBeforeLimit() {
        String longWord = "a".repeat(250);
        String result = MarkdownExcerpt.of(longWord);
        assertNotNull(result);
        assertTrue(result.endsWith("\u2026"));
        assertTrue(result.length() == MarkdownExcerpt.MAX_LENGTH + 1);
    }

    @Test
    @DisplayName("Truncates exactly at boundary")
    void truncatesExactlyAtBoundary() {
        String text = "a".repeat(MarkdownExcerpt.MAX_LENGTH - 5) + " palabra";
        String result = MarkdownExcerpt.of(text);
        assertNotNull(result);
        assertTrue(result.endsWith("\u2026"));
    }

    @Test
    @DisplayName("Returns null when empty")
    void returnsNullWhenEmpty() {
        assertNull(MarkdownExcerpt.of("```code```"));
        assertNull(MarkdownExcerpt.of("![img](x.png)"));
        assertNull(MarkdownExcerpt.of("   "));
        assertNull(MarkdownExcerpt.of("\t\n"));
        assertNull(MarkdownExcerpt.of(""));
    }

    @Test
    @DisplayName("Returns null for null")
    void returnsNullForNull() {
        assertNull(MarkdownExcerpt.of(null));
    }

    @Test
    @DisplayName("Handles accents and emojis")
    void handlesAccentsAndEmojis() {
        String markdown = "# Excepción: ¡ñandú! 😊 Prueba";
        String result = MarkdownExcerpt.of(markdown);
        assertEquals("Excepción: ¡ñandú! 😊 Prueba", result);
    }

    @Test
    @DisplayName("Mixed Markdown cleaned completely")
    void mixedMarkdownCleaned() {
        String markdown = "# Titulo\n\n**bold** _italic_ ~~strike~~\n\n[link](http://x.com)\n\n`inline`\n\n"
                + "```\nblock\n```\n\n> quote\n\n- list\n\n1. first\n\n| a | b |\n|---|---|\n| c | d |";
        String result = MarkdownExcerpt.of(markdown);
        assertNotNull(result);
        assertTrue(!result.contains("#"));
        assertTrue(!result.contains("**"));
        assertTrue(!result.contains("*"));
        assertTrue(!result.contains("~~"));
        assertTrue(!result.contains("`"));
        assertTrue(!result.contains("!["));
        assertTrue(!result.contains("]("));
        assertTrue(!result.contains(">"));
        assertTrue(!result.contains("|"));
        assertTrue(!result.contains("- "));
        assertTrue(result.contains("Titulo"));
        assertTrue(result.contains("bold"));
        assertTrue(result.contains("inline"));
        assertTrue(result.contains("quote"));
    }

    @Test
    @DisplayName("HTML: strips the tags and keeps the text")
    void htmlLosesItsTags() {
        assertEquals("Hola mundo", MarkdownExcerpt.of("<p>Hola <b>mundo</b></p>", "HTML"));
        assertEquals("a b", MarkdownExcerpt.of("<p>a</p>\n<p>b</p>", "HTML"));
    }

    @Test
    @DisplayName("HTML: Markdown syntax is not interpreted")
    void htmlKeepsMarkdownCharacters() {
        assertEquals("2 * 3 * 4 y # no es titulo", MarkdownExcerpt.of("<p>2 * 3 * 4 y # no es titulo</p>", "HTML"));
    }

    @Test
    @DisplayName("HTML: script content and entities")
    void htmlDropsScriptAndDecodesEntities() {
        assertEquals("antes despues", MarkdownExcerpt.of("antes <script>alert(1)</script> despues", "HTML"));
        assertEquals("a & b <c>", MarkdownExcerpt.of("a &amp; b &lt;c&gt;", "HTML"));
    }

    @Test
    @DisplayName("HTML: a tag cut by the 1000-character prefix leaves no markup behind")
    void htmlTagCutByThePrefix() {
        final String prefix = ("<p>" + "palabra ".repeat(200) + "</p>").substring(0, 1000 - 40)
                + "<a href=\"https://example.com/un/enlace/largo";
        final String result = MarkdownExcerpt.of(prefix, "HTML");
        assertNotNull(result);
        assertTrue(!result.contains("<"));
        assertTrue(!result.contains("href"));
        assertTrue(result.length() <= MarkdownExcerpt.MAX_LENGTH + 1);
    }

    @Test
    @DisplayName("HTML: nothing readable gives null")
    void htmlWithoutTextIsNull() {
        assertNull(MarkdownExcerpt.of("<script>x</script><img src=\"a.png\">", "HTML"));
        assertNull(MarkdownExcerpt.of("<p> </p>", "HTML"));
    }

    @Test
    @DisplayName("MARKDOWN, TEXT and null formats go through the Markdown rules")
    void otherFormatsAreUnchanged() {
        assertEquals("Titulo", MarkdownExcerpt.of("# Titulo", "MARKDOWN"));
        assertEquals("Titulo", MarkdownExcerpt.of("# Titulo", null));
        assertEquals("<b>negrita</b>", MarkdownExcerpt.of("<b>negrita</b>", "MARKDOWN"));
        assertEquals("<b>x</b>", MarkdownExcerpt.of("<b>x</b>", "TEXT"));
        assertNull(MarkdownExcerpt.of(null, "HTML"));
    }
}
