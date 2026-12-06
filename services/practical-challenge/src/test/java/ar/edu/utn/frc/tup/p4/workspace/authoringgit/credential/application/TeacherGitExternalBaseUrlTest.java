package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The canonical external origin of the clone command is configuration, never a
 * request header: a missing or unsafe value is refused instead of minting a
 * command toward an attacker.
 */
class TeacherGitExternalBaseUrlTest {

    @Test
    void acceptsAnHttpsOriginAndRemovesTheTrailingSlash() {
        assertThat(TeacherGitExternalBaseUrl.require("https://practicos.example.test"))
                .isEqualTo("https://practicos.example.test");
        assertThat(TeacherGitExternalBaseUrl.require("  https://practicos.example.test/  "))
                .isEqualTo("https://practicos.example.test");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void refusesAMissingOrigin(String configured) {
        assertThatThrownBy(() -> TeacherGitExternalBaseUrl.require(configured))
                .isInstanceOf(TeacherGitBaseUrlNotConfiguredException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://practicos.example.test",
            "https://user:secret@practicos.example.test",
            "https://practicos.example.test/path",
            "https://practicos.example.test/?query=1",
            "https://practicos.example.test/#fragment",
            "https:///missing-host",
            "practicos.example.test",
            "https://"
    })
    void refusesAnUnsafeOrigin(String configured) {
        assertThatThrownBy(() -> TeacherGitExternalBaseUrl.require(configured))
                .isInstanceOf(TeacherGitBaseUrlNotConfiguredException.class);
    }
}
