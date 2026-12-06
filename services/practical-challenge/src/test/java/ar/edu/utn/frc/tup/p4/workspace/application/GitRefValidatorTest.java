package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GitRefValidatorTest {

    @Test
    void acceptsABranchName() {
        assertThat(GitRefValidator.validate("feature/attempt-1"))
                .isEqualTo("feature/attempt-1");
    }

    @Test
    void acceptsACommitSha() {
        assertThat(GitRefValidator.validate("0123456789abcdef0123456789abcdef01234567"))
                .isEqualTo("0123456789abcdef0123456789abcdef01234567");
    }

    @Test
    void acceptsAnAbsentReference() {
        assertThat(GitRefValidator.validate(null)).isNull();
        assertThat(GitRefValidator.validate("  ")).isEqualTo("  ");
    }

    @Test
    void rejectsAReferenceWithIllegalCharacters() {
        assertThatThrownBy(() -> GitRefValidator.validate("main?per_page=1"))
                .isInstanceOf(InvalidWorkspacePathException.class);
    }

    @Test
    void rejectsAReferenceThatTraversesThePath() {
        assertThatThrownBy(() -> GitRefValidator.validate("../secrets"))
                .isInstanceOf(InvalidWorkspacePathException.class);
    }
}
