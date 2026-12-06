package ar.edu.utn.frc.tup.p4.clients;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Only values shaped like a GitHub token are accepted, and none is ever printed. */
class GitHubTokenTest {

    private static final String FINE_GRAINED = "github_pat_11ABCDEFG0123456789_abcdefghijklmnopqrstuvwxyz";

    @Test
    void acceptsAFineGrainedAndAClassicToken() {
        assertThat(GitHubToken.isWellFormed(FINE_GRAINED)).isTrue();
        assertThat(GitHubToken.isWellFormed("ghp_" + "A1b2".repeat(9))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "mi-clave", "github_pat_corto", "gho_abcdefghijklmnopqrstuvwxyz0123456789",
            "github_pat_abcdefghijklmnopqrstuvwxyz ok", "ghp_abcdefghijklmnopqrstuvwxyz0123456789\n"})
    void rejectsAnythingElse(String value) {
        assertThat(GitHubToken.isWellFormed(value)).isFalse();
        assertThatThrownBy(() -> new GitHubToken(value)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void neverPrintsTheToken() {
        assertThat(new GitHubToken(FINE_GRAINED).toString()).doesNotContain("github_pat_");
    }
}
