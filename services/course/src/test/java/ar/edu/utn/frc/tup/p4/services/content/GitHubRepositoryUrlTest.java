package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Only a GitHub repository URL is accepted, and only its owner, name and ref are kept. */
class GitHubRepositoryUrlTest {

    @ParameterizedTest
    @CsvSource(value = {
            "https://github.com/utn/tp-final, utn, tp-final, NULL",
            "https://github.com/utn/tp-final/, utn, tp-final, NULL",
            "https://github.com/utn/tp-final.git, utn, tp-final, NULL",
            "http://www.github.com/UTN/TP.Final, UTN, TP.Final, NULL",
            "'  https://GitHub.com/utn/tp-final  ', utn, tp-final, NULL",
            "https://github.com/utn/tp-final#readme, utn, tp-final, NULL",
            "https://github.com/utn/tp-final/tree/main, utn, tp-final, main",
            "https://github.com/utn/tp-final/tree/feature/login/, utn, tp-final, feature/login",
            "https://github.com/utn/tp-final/tree/v1.2.0, utn, tp-final, v1.2.0"},
            nullValues = "NULL")
    void keepsTheOwnerTheNameAndTheRef(String url, String owner, String name, String ref) {
        assertThat(GitHubRepositoryUrl.parse(url)).isEqualTo(new GitHubRepositoryUrl(owner, name, ref));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://gitlab.com/utn/tp-final",
            "https://github.com.evil.io/utn/tp-final",
            "https://raw.githubusercontent.com/utn/tp-final/main/README.md",
            "ftp://github.com/utn/tp-final",
            "javascript:alert(1)",
            "github.com/utn/tp-final",
            "https://user:pass@github.com/utn/tp-final",
            "https://github.com:8443/utn/tp-final",
            "https://github.com/utn/tp-final?tab=readme",
            "https://github.com/utn",
            "https://github.com/",
            "https://github.com/utn/tp-final/blob/main/README.md",
            "https://github.com/utn/tp-final/issues",
            "https://github.com/utn/tp-final/tree",
            "https://github.com/utn/tp-final/tree/../../etc",
            "https://github.com/utn/tp-final/tree/a//b",
            "https://github.com/utn/tp final",
            "https://github.com/-utn/tp-final",
            "https://github.com/utn/..",
            "https://github.com/utn/tp-final/tree/rama%20rara",
            "https://github.com/utn/tp-final/tree/<script>",
            "   "})
    void rejectsAnythingThatIsNotAGitHubRepository(String url) {
        assertInvalid(url);
    }

    @Test
    void rejectsAMissingOrTooLongUrl() {
        assertInvalid(null);
        assertInvalid("https://github.com/utn/" + "a".repeat(2048));
    }

    private static void assertInvalid(String url) {
        assertThatThrownBy(() -> GitHubRepositoryUrl.parse(url))
                .isInstanceOfSatisfying(CourseException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_URL_INVALID);
                });
    }
}
