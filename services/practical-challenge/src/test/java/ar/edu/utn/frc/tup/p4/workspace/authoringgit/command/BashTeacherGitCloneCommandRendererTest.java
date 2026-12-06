package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract of the compact readable Bash command: one line, no comments, no Base64, no download, the
 * full script inline, the one-use bootstrap as a quoted argument and the canonical host/path/challenge
 * derived before rendering. The shared factory owns malicious-input validation; this renderer only
 * derives the values it must bind and quote.
 */
class BashTeacherGitCloneCommandRendererTest {

    private static final String BOOTSTRAP = "bootstrapCode_0123456789abcdefghijklmnop";
    private static final String EXCHANGE = "https://gateway.example.edu/api/practical-challenge"
            + "/git-local/bootstrap/exchange";
    private static final String CHALLENGE_ID = "3f1c2b4a-5d6e-4f70-8a9b-0c1d2e3f4a5b";
    private static final String CLONE = "https://gateway.example.edu/api/practical-challenge/challenges/"
            + CHALLENGE_ID + "/git-local/repository.git";
    private static final String HOST = "gateway.example.edu";
    private static final String REPOSITORY_PATH = "api/practical-challenge/challenges/" + CHALLENGE_ID
            + "/git-local/repository.git";
    private static final String REPOSITORY_SLUG = "add-two-numbers-professor";
    private static final Instant EXPIRES = Instant.parse("2099-01-01T00:00:00Z");

    private static TeacherGitCloneCommandInput input(String exchange, String clone) {
        return new TeacherGitCloneCommandInput(BOOTSTRAP, exchange, clone, REPOSITORY_SLUG, EXPIRES);
    }

    private static TeacherGitCloneCommandInput validInput() {
        return input(EXCHANGE, CLONE);
    }

    private static String rendered() {
        return BashTeacherGitCloneCommandRenderer.render(validInput());
    }

    @Test
    void rendersOneCompactReadableLineWithoutBase64OrADownload() {
        String command = rendered();

        assertThat(command).startsWith("bash -c 'set +x; ")
                .doesNotContain("\n", "\r", "Base64", "base64")
                .doesNotContain("Invoke-Expression", "eval ", "curl -L", "--location", "jq", "python",
                        "builtin read", "expires_at", EXPIRES.toString())
                .contains("set +x", "set -o pipefail", "builtin printf", "builtin unset",
                        "response=$(builtin command curl -q -f -s", "--write-out \"%{http_code}\"",
                        "${response: -3}", "token=${response%???}", "git \"credential-$1\" $helper_opts store",
                        "credential.helper=", "credential.helper=\"$helper${helper_opts:+ $helper_opts}\"",
                        "credential.useHttpPath=true", "credential.username");
    }

    @Test
    void passesTheValidatedValuesAsSeparateQuotedArguments() {
        String command = rendered();

        assertThat(command).contains("tpi-teacher-git '" + EXCHANGE + "'")
                .contains("'" + CLONE + "'")
                .contains("'" + HOST + "'")
                .contains("'" + REPOSITORY_PATH + "'")
                .contains("'" + BOOTSTRAP + "'")
                .contains("'" + CHALLENGE_ID + "'")
                .endsWith("'" + REPOSITORY_SLUG + "'")
                .doesNotContain("challenge-" + CHALLENGE_ID);
    }

    @Test
    void derivesTheGcmHostAndPathAndChallengeIdFromTheCanonicalCloneUrl() {
        String command = rendered();

        assertThat(command).contains("'" + HOST + "'")
                .contains("'" + REPOSITORY_PATH + "'")
                .contains("host=$3", "repo_path=$4", "challenge_id=$6", "folder=$7");
    }

    @Test
    void quotesAnApostropheInAValueWithoutBreakingTheOuterCommand() {
        String prefix = "/api/it's";
        String exchange = "https://gateway.example.edu" + prefix + "/git-local/bootstrap/exchange";
        String clone = "https://gateway.example.edu" + prefix + "/challenges/" + CHALLENGE_ID
                + "/git-local/repository.git";

        String command = BashTeacherGitCloneCommandRenderer.render(input(exchange, clone));

        assertThat(command).contains("it'\\''s").doesNotContain("\n", "\r");
    }

    @Test
    void theShippedTemplateLoadsAsOneLineAndIsSafeToWrapInSingleQuotes() {
        String template = BashTeacherGitCloneCommandRenderer.loadTemplate(
                BashTeacherGitCloneCommandRenderer.TEMPLATE_RESOURCE).strip();

        assertThat(template).startsWith("set +x;")
                .doesNotContain("\n", "\r", "'", "@@", "; #")
                .doesNotStartWith("#");
    }

    @Test
    void theTemplateFileIsCommittedWithLfOnly() throws Exception {
        try (InputStream in = BashTeacherGitCloneCommandRendererTest.class.getClassLoader()
                .getResourceAsStream(BashTeacherGitCloneCommandRenderer.TEMPLATE_RESOURCE)) {
            assertThat(in).isNotNull();
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).doesNotContain("\r");
        }
    }

    @Test
    void normalisesEveryLineEndingEvenThoughTheTemplateIsOneLine() {
        assertThat(BashTeacherGitCloneCommandRenderer.normalizeLineEndings("a\r\nb\rc"))
                .isEqualTo("a\nb\nc");
    }

    @Test
    void aMissingTemplateFailsFastNamingTheResource() {
        assertThatThrownBy(() -> BashTeacherGitCloneCommandRenderer.loadTemplate(
                "launch/does-not-exist.tpl"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Bash teacher Git clone script template not found on the classpath: "
                        + "launch/does-not-exist.tpl");
    }
}
