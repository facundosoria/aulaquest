package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract of the short download commands and of the downloadable scripts.
 *
 * <p>Each short command downloads the canonical public script with the same one-use bootstrap the
 * full command embeds, so both variants expose one rendering of the shipped templates. The script
 * URL comes from configuration; a foreign origin, a query, a fragment, user info or a path outside
 * the canonical public routes fails closed before a command is produced.
 */
class TeacherGitLaunchRenderingTest {

    private static final String BOOTSTRAP = "bootstrapCode_0123456789abcdefghijklmnop";
    private static final String EXCHANGE = "https://gateway.example.edu/api/practical-challenge"
            + "/git-local/bootstrap/exchange";
    private static final String CHALLENGE_ID = "3f1c2b4a-5d6e-4f70-8a9b-0c1d2e3f4a5b";
    private static final String CLONE = "https://gateway.example.edu/api/practical-challenge/challenges/"
            + CHALLENGE_ID + "/git-local/repository.git";
    private static final String REPOSITORY_SLUG = "add-two-numbers-professor";
    private static final String PS_SCRIPT = "https://gateway.example.edu/api/practical-challenge/public"
            + "/teacher-git/clone.ps1";
    private static final String SH_SCRIPT = "https://gateway.example.edu/api/practical-challenge/public"
            + "/teacher-git/clone.sh";
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    private static final Instant EXPIRES = Instant.parse("2099-01-01T00:00:00Z");

    private static TemplateTeacherGitCloneCommandFactory factory() {
        return new TemplateTeacherGitCloneCommandFactory(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static TeacherGitCloneCommandInput input() {
        return new TeacherGitCloneCommandInput(BOOTSTRAP, EXCHANGE, CLONE, REPOSITORY_SLUG, EXPIRES);
    }

    private static String buildShort(String scriptUrl) {
        return factory().buildShort(input(), scriptUrl);
    }

    private static String buildShortBash(String scriptUrl) {
        return factory().buildShortBash(input(), scriptUrl);
    }

    private static String buildBashScript() {
        return factory().buildBashScript(input());
    }

    @Test
    void shortPowerShellDownloadsTheCanonicalScriptAndRunsIt() {
        String expectedUrl = PS_SCRIPT + "?bootstrap_code=" + BOOTSTRAP;

        assertThat(buildShort(PS_SCRIPT)).isEqualTo("irm '" + expectedUrl + "' | iex");
    }

    @Test
    void shortBashDownloadsTheCanonicalScriptAndRunsIt() {
        String expectedUrl = SH_SCRIPT + "?bootstrap_code=" + BOOTSTRAP;

        assertThat(buildShortBash(SH_SCRIPT)).isEqualTo("curl -fsS '" + expectedUrl + "' | bash");
    }

    @Test
    void shortAndFullVariantsShareTheSameBootstrapAndContainNoReusableCredential() {
        String shortPowerShell = buildShort(PS_SCRIPT);
        String shortBash = buildShortBash(SH_SCRIPT);
        String fullPowerShell = factory().build(input());
        String fullBash = factory().buildBash(input());

        assertThat(shortPowerShell).contains(BOOTSTRAP).doesNotContain("\n", "\r");
        assertThat(shortBash).contains(BOOTSTRAP).doesNotContain("\n", "\r");
        assertThat(fullPowerShell).contains(BOOTSTRAP);
        assertThat(fullBash).contains(BOOTSTRAP);
        assertThat(shortPowerShell + shortBash + fullPowerShell + fullBash)
                .doesNotMatch("(?i)password=[A-Za-z0-9+/=_-]{16,}");
        assertThat(shortPowerShell + shortBash).doesNotContain("bearer", "password");
    }

    @Test
    void shortCommandsStillRefuseAnExpiredBootstrap() {
        TeacherGitCloneCommandInput expired = new TeacherGitCloneCommandInput(BOOTSTRAP, EXCHANGE, CLONE,
                REPOSITORY_SLUG, NOW.minusSeconds(1));

        assertThatThrownBy(() -> factory().buildShort(expired, PS_SCRIPT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> factory().buildShortBash(expired, SH_SCRIPT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "http://gateway.example.edu/api/practical-challenge/public/teacher-git/clone.ps1",
        "https://user:secret@gateway.example.edu/api/practical-challenge/public/teacher-git/clone.ps1",
        "https://gateway.example.edu/api/practical-challenge/public/teacher-git/clone.ps1?x=1",
        "https://gateway.example.edu/api/practical-challenge/public/teacher-git/clone.ps1#frag",
        "https://other.example.edu/api/practical-challenge/public/teacher-git/clone.ps1",
        "https://gateway.example.edu/another-prefix/public/teacher-git/clone.ps1",
        "https://gateway.example.edu/api/practical-challenge/teacher-git/clone.ps1",
        "https://gateway.example.edu/api/practical-challenge/public/teacher-git/other.ps1",
        "https://gateway.example.edu/api/practical-challenge/public/teacher-git/clone.ps1/../x",
        "https://gateway.example.edu/api/practical-challenge/public/teacher-git/clone.ps1'",
        "not a url"})
    void shortCommandsRejectAnUnsafeOrForeignScriptUrl(String scriptBaseUrl) {
        assertThatThrownBy(() -> buildShort(scriptBaseUrl)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shortBashRejectsAPowerShellScriptPath() {
        assertThatThrownBy(() -> buildShortBash(PS_SCRIPT)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void downloadableBashScriptIsTheSameTemplateWithItsOwnArguments() {
        String script = buildBashScript();

        assertThat(script).startsWith("set +x; set -- ")
                .contains("'" + EXCHANGE + "'", "'" + CLONE + "'", "'gateway.example.edu'",
                        "'api/practical-challenge/challenges/" + CHALLENGE_ID + "/git-local/repository.git'",
                        "'" + BOOTSTRAP + "'", "'" + CHALLENGE_ID + "'", "'" + REPOSITORY_SLUG + "'")
                .contains("set +x; set -o pipefail", "credential-$1", "folder=$7",
                        "target=\"$folder\"")
                .doesNotContain("bash -c", "\r", "challenge-" + CHALLENGE_ID)
                .doesNotMatch("(?i)password=[A-Za-z0-9+/=_-]{16,}");
        assertThat(script.indexOf("set +x;"))
                .isLessThan(script.indexOf("set -- '"));
        assertThat(script.indexOf("set -- '"))
                .isLessThan(script.indexOf("exchange_url=$1"));
        assertThat(script.strip()).endsWith(
                "builtin unset response token credential payload bearer password");
    }

    @Test
    void fullAndDownloadedScriptsUseTheSameStandardFolder() {
        String fullBash = factory().buildBash(input());
        String fullPowerShell = factory().build(input());
        String downloadedBash = buildBashScript();

        assertThat(fullBash).contains("'" + REPOSITORY_SLUG + "'")
                .doesNotContain("[challenge-" + CHALLENGE_ID + "]");
        assertThat(fullPowerShell).contains("$target='" + REPOSITORY_SLUG + "'");
        assertThat(downloadedBash).contains("'" + REPOSITORY_SLUG + "'", "target=\"$folder\"");
        assertThat(fullBash).contains("'" + REPOSITORY_SLUG + "'")
                .doesNotContain("'challenge-" + CHALLENGE_ID + "'");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Upper-Case", "has space", "under_score", "-leading", "trailing-",
        "a2345678901234567890123456789012345678901234567890123456789012345678901234567890"})
    void rejectsAnUnusableRepositoryFolder(String slug) {
        TeacherGitCloneCommandInput invalid = new TeacherGitCloneCommandInput(
                BOOTSTRAP, EXCHANGE, CLONE, slug, EXPIRES);

        assertThatThrownBy(() -> factory().build(invalid))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The repository folder is not usable");
        assertThatThrownBy(() -> factory().buildBash(invalid))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void downloadablePowerShellScriptIsTheExactFullCommandText() {
        String full = factory().build(input());

        assertThat(full).startsWith("& {").endsWith("}")
                .contains("$bootstrap='" + BOOTSTRAP + "'", "irm -Method Post")
                .doesNotContain("\n", "\r");
    }
}
