package ar.edu.utn.frc.tup.p4.community.posts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ContentFormatTest {

    @Test
    void readsEveryStoredFormat() {
        assertThat(ContentFormat.of("MARKDOWN")).isEqualTo(ContentFormat.MARKDOWN);
        assertThat(ContentFormat.of("HTML")).isEqualTo(ContentFormat.HTML);
        assertThat(ContentFormat.of("TEXT")).isEqualTo(ContentFormat.TEXT);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "html", "PDF"})
    void nullAndUnknownReadAsMarkdown(final String value) {
        assertThat(ContentFormat.of(value)).isEqualTo(ContentFormat.MARKDOWN);
    }

    @Test
    void onlyHtmlIsHtml() {
        assertThat(ContentFormat.isHtml("HTML")).isTrue();
        assertThat(ContentFormat.isHtml("MARKDOWN")).isFalse();
        assertThat(ContentFormat.isHtml("TEXT")).isFalse();
        assertThat(ContentFormat.isHtml(null)).isFalse();
    }

    @Test
    void patternsMatchTheAcceptedValues() {
        assertThat("MARKDOWN").matches(ContentFormat.POST_PATTERN);
        assertThat("HTML").matches(ContentFormat.POST_PATTERN);
        assertThat("TEXT").doesNotMatch(ContentFormat.POST_PATTERN);
        assertThat("MARKDOWN").matches(ContentFormat.COMMENT_PATTERN);
        assertThat("TEXT").doesNotMatch(ContentFormat.COMMENT_PATTERN);
        assertThat("HTML").doesNotMatch(ContentFormat.COMMENT_PATTERN);
    }
}
