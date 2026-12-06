package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Git's check-ref-format grammar is broader than ASCII whitespace rules: valid
 * branch names may carry non-ASCII whitespace and are longer than a Postgres
 * btree tuple. The public type must accept every Git-valid head and reject only
 * the characters Git actually prohibits.
 */
class TemplateRefTest {

    @Test
    void acceptsNonAsciiWhitespaceAndLongNestedHeads() {
        String unicode = "refs/heads/feature/\u2003branch\u0085name";
        String longNested = "refs/heads/" + ("deep/".repeat(300)) + "branch";

        assertThat(new TemplateRef(unicode, "a".repeat(40)).branch()).contains("\u2003");
        assertThat(new TemplateRef(longNested, "b".repeat(40)).refName()).hasSizeGreaterThan(1500);
        assertThat(TemplateRef.digest(longNested)).hasSize(64);
    }

    @Test
    void rejectsOnlyGitProhibitedGrammar() {
        assertThatThrownBy(() -> new TemplateRef("refs/heads/bad name", "a".repeat(40)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TemplateRef("refs/heads/bad..name", "a".repeat(40)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TemplateRef("refs/heads/.hidden", "a".repeat(40)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TemplateRef("refs/heads/bad.lock", "a".repeat(40)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TemplateRef("refs/heads/bad~name", "a".repeat(40)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void zeroAcceptsBothSha1AndSha256Widths() {
        assertThat(TemplateRef.isZero("0".repeat(40))).isTrue();
        assertThat(TemplateRef.isZero("0".repeat(64))).isTrue();
        assertThat(TemplateRef.isZero("0".repeat(39))).isFalse();
        assertThat(TemplateRef.isZero("a".repeat(40))).isFalse();
    }
}
