package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract of the command a teacher pastes: one readable line, the full script visible without
 * encoding, the one-use bootstrap allowed in the pasted text and no reusable credential anywhere.
 * Inputs that could put another host or another path into the command fail closed.
 */
class TeacherGitCloneCommandFactoryTest {

    private static final String BOOTSTRAP = "bootstrapCode_0123456789abcdefghijklmnop";
    private static final String EXCHANGE = "https://gateway.example.edu/api/practical-challenge"
            + "/git-local/bootstrap/exchange";
    private static final String CHALLENGE_ID = "3f1c2b4a-5d6e-4f70-8a9b-0c1d2e3f4a5b";
    private static final String CLONE = "https://gateway.example.edu/api/practical-challenge/challenges/"
            + CHALLENGE_ID + "/git-local/repository.git";
    private static final String REPOSITORY_SLUG = "add-two-numbers-professor";
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    private static final Instant EXPIRES = Instant.parse("2099-01-01T00:00:00Z");

    private static TemplateTeacherGitCloneCommandFactory factory() {
        return new TemplateTeacherGitCloneCommandFactory(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static TeacherGitCloneCommandInput input(String exchange, String clone, String bootstrap,
            String repositorySlug, Instant expiresAt) {
        return new TeacherGitCloneCommandInput(bootstrap, exchange, clone, repositorySlug, expiresAt);
    }

    private static TeacherGitCloneCommandInput validInput() {
        return input(EXCHANGE, CLONE, BOOTSTRAP, REPOSITORY_SLUG, EXPIRES);
    }

    private static String build(TeacherGitCloneCommandInput input) {
        return factory().build(input);
    }

    @Test
    void buildsOneReadableLineWithTheWholeScriptVisible() {
        String command = build(validInput());

        assertThat(command).doesNotContain("\n").doesNotContain("\r");
        assertThat(command).startsWith("& {").endsWith("}");
        assertThat(command).contains(BOOTSTRAP, EXCHANGE, CLONE, "teacher-git");
        assertThat(command).contains("irm -Method Post", "$git.Source credential-manager", "clone $cloneUrl");
        assertThat(command).doesNotContain("FromBase64String", "Invoke-Expression", "IEX",
                "Convert]::FromBase64", "Invoke-RestMethod", "#");
        assertThat(command).doesNotContain("{;", ";}", ";;");
    }

    @Test
    void keepsSemicolonSequencesInThePrivatePathExactly() {
        String base = "https://gateway.example.edu/api;else;;x/practical-challenge";
        String exchange = base + "/git-local/bootstrap/exchange";
        String clone = base + "/challenges/" + CHALLENGE_ID + "/git-local/repository.git";

        assertThat(build(input(exchange, clone, BOOTSTRAP, REPOSITORY_SLUG, EXPIRES)))
                .contains(exchange, clone);
    }

    @Test
    void theCommandNeverCarriesAReusableCredential() {
        String command = build(validInput());

        assertThat(command).doesNotMatch("(?i)password=[A-Za-z0-9+/=_-]{16,}");
        assertThat(command).contains("$bearer=$answer.bearer_token")
                .contains("password=$bearer");
    }

    @Test
    void theOneUseBootstrapIsTheOnlySecretInThePastedText() {
        assertThat(build(validInput())).contains("$bootstrap='" + BOOTSTRAP + "'");
    }

    @Test
    void theCommandTargetsTheStandardRepositoryFolderNotTheChallengeId() {
        String command = build(input(EXCHANGE, CLONE, BOOTSTRAP, REPOSITORY_SLUG, EXPIRES));

        assertThat(command).contains("$target='" + REPOSITORY_SLUG + "'")
                .doesNotContain("$target='challenge-'", "challenge-" + CHALLENGE_ID);
    }

    @Test
    void theInputRedactsTheBootstrapWhenItIsLogged() {
        assertThat(validInput().toString()).doesNotContain(BOOTSTRAP)
                .contains("bootstrapCode=***");
    }

    @Test
    void buildBashValidatesTheInputBeforeDelegating() {
        assertThatThrownBy(() -> factory().buildBash(input(EXCHANGE, CLONE, "short", REPOSITORY_SLUG, EXPIRES)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bootstrap code is not usable");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
        "short",
        "has space 0123456789abcdefghijklmnop",
        "quote'0123456789abcdefghijklmnop",
        "semi;colon0123456789abcdefghijklmnop",
        "slash/0123456789abcdefghijklmnop",
        "$variable0123456789abcdefghijklmnop"})
    void rejectsAnUnusableBootstrap(String bootstrap) {
        assertThatThrownBy(() -> build(input(EXCHANGE, CLONE, bootstrap, REPOSITORY_SLUG, EXPIRES)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bootstrap code is not usable");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "http://gateway.example.edu/api/practical-challenge/git-local/bootstrap/exchange",
        "https://user:secret@gateway.example.edu/api/practical-challenge/git-local/bootstrap/exchange",
        "https://gateway.example.edu/api/practical-challenge/git-local/bootstrap/exchange?x=1",
        "https://gateway.example.edu/api/practical-challenge/git-local/bootstrap/exchange#frag",
        "https://gateway.example.edu/api/practical-challenge/git-local/bootstrap/other",
        "not a url"})
    void rejectsAnUnsafeExchangeUrl(String exchange) {
        assertThatThrownBy(() -> build(input(exchange, CLONE, BOOTSTRAP, REPOSITORY_SLUG, EXPIRES)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "http://gateway.example.edu/api/practical-challenge/challenges/" + CHALLENGE_ID
                + "/git-local/repository.git",
        "https://user:secret@gateway.example.edu/api/practical-challenge/challenges/" + CHALLENGE_ID
                + "/git-local/repository.git",
        "https://gateway.example.edu/api/practical-challenge/challenges/" + CHALLENGE_ID
                + "/git-local/repository.git?token=1",
        "https://gateway.example.edu/api/practical-challenge/challenges/" + CHALLENGE_ID
                + "/git-local/repository.git#frag",
        "https://other.example.edu/api/practical-challenge/challenges/" + CHALLENGE_ID
                + "/git-local/repository.git",
        "https://gateway.example.edu/another-prefix/challenges/" + CHALLENGE_ID
                + "/git-local/repository.git",
        "https://gateway.example.edu/api/practical-challenge/challenges/not-a-uuid"
                + "/git-local/repository.git",
        "https://gateway.example.edu/api/practical-challenge/challenges/" + CHALLENGE_ID
                + "/git-local/other.git"})
    void rejectsAnUnsafeOrMismatchedCloneUrl(String clone) {
        assertThatThrownBy(() -> build(input(EXCHANGE, clone, BOOTSTRAP, REPOSITORY_SLUG, EXPIRES)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAnExpiredOneUseWindow() {
        assertThatThrownBy(() -> build(input(EXCHANGE, CLONE, BOOTSTRAP, REPOSITORY_SLUG, NOW.minusSeconds(1))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void rejectsAnAbsentExpiry() {
        assertThatThrownBy(() -> build(input(EXCHANGE, CLONE, BOOTSTRAP, REPOSITORY_SLUG, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAnAbsentInput() {
        assertThatThrownBy(() -> build(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
