package ar.edu.utn.frc.tup.p4.community.posts.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HtmlTextTest {

    @Test
    @DisplayName("Returns null for null input")
    void nullStaysNull() {
        assertThat(HtmlText.toPlain(null)).isNull();
    }

    @Test
    @DisplayName("Removes tags and keeps their text, separating adjacent blocks")
    void removesTags() {
        assertThat(HtmlText.toPlain("<p>Hola <b>mundo</b></p><p>Segundo</p>").replaceAll("\\s+", " ").strip())
                .isEqualTo("Hola mundo Segundo");
        assertThat(HtmlText.toPlain("uno<br>dos")).isEqualTo("uno dos");
    }

    @Test
    @DisplayName("Drops script and style content, closed or not")
    void dropsScriptAndStyle() {
        assertThat(HtmlText.toPlain("a<script>alert(1)</script>b").replaceAll("\\s+", "")).isEqualTo("ab");
        assertThat(HtmlText.toPlain("a<style>p{color:red}</style>b").replaceAll("\\s+", "")).isEqualTo("ab");
        assertThat(HtmlText.toPlain("a<SCRIPT type=\"x\">alert(1)").strip()).isEqualTo("a");
    }

    @Test
    @DisplayName("Drops comments")
    void dropsComments() {
        assertThat(HtmlText.toPlain("a<!-- oculto -->b").replaceAll("\\s+", "")).isEqualTo("ab");
        assertThat(HtmlText.toPlain("a<!-- sin cierre").strip()).isEqualTo("a");
    }

    @Test
    @DisplayName("A greater-than sign inside a quoted attribute does not end the tag")
    void quotedAttributeWithGreaterThan() {
        assertThat(HtmlText.toPlain("<a title=\"1 > 0\">enlace</a>").strip()).isEqualTo("enlace");
    }

    @Test
    @DisplayName("Drops a tag cut by the end of the text")
    void dropsCutTag() {
        assertThat(HtmlText.toPlain("texto <a href=\"https://example.com/abc").strip()).isEqualTo("texto");
        assertThat(HtmlText.toPlain("texto <div cla").strip()).isEqualTo("texto");
    }

    @Test
    @DisplayName("Keeps a less-than sign that does not open a tag")
    void keepsLooseLessThan() {
        assertThat(HtmlText.toPlain("si a < b entonces")).isEqualTo("si a < b entonces");
    }

    @Test
    @DisplayName("Decodes basic and numeric entities after the tags are gone")
    void decodesEntities() {
        assertThat(HtmlText.toPlain("a&nbsp;b &amp; c &lt;b&gt; &quot;d&quot; &#39;e&#39;"))
                .isEqualTo("a b & c <b> \"d\" 'e'");
        assertThat(HtmlText.toPlain("&#233;&#xE9;")).isEqualTo("éé");
        assertThat(HtmlText.toPlain("&#0;&#1114112;").strip()).isEmpty();
        assertThat(HtmlText.toPlain("&amp;lt;")).isEqualTo("&lt;");
    }

    @Test
    @DisplayName("An escaped tag is text, not a tag")
    void escapedTagIsText() {
        assertThat(HtmlText.toPlain("&lt;script&gt;alert(1)&lt;/script&gt;")).isEqualTo("<script>alert(1)</script>");
    }
}
