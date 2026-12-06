package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandInput;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.IssuedTeacherGitBootstrap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapExchange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapExchangeRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapExchangeResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapResponse;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Show-once material must never reach a log through the default record
 * {@code toString()}.
 */
class TeacherGitTokenRedactionTest {

    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    @Test
    void issuedBootstrapRedactsTheClearCode() {
        String text = new IssuedTeacherGitBootstrap(UUID.randomUUID(), "clear-bootstrap", "challenge-1",
                "https://github.com/org/repo", "repo", NOW).toString();
        assertThat(text).doesNotContain("clear-bootstrap").contains("REDACTED");
    }

    @Test
    void exchangeRedactsTheBearer() {
        String text = new TeacherGitBootstrapExchange(UUID.randomUUID(), "challenge-1", "clear-bearer", NOW)
                .toString();
        assertThat(text).doesNotContain("clear-bearer").contains("REDACTED");
    }

    @Test
    void wireBootstrapResponseRedactsTheBootstrapAndTheCommandThatEmbedsIt() {
        String text = new TeacherGitBootstrapResponse("clear-bootstrap", "https://practicos.example.test/clone",
                "https://practicos.example.test/exchange", NOW, "command with clear-bootstrap",
                "bash command with clear-bootstrap", "irm short with clear-bootstrap | iex",
                "curl short with clear-bootstrap | bash").toString();
        assertThat(text).doesNotContain("clear-bootstrap").contains("REDACTED");
    }

    @Test
    void wireExchangeResponseRedactsTheBearer() {
        String text = new TeacherGitBootstrapExchangeResponse(UUID.randomUUID(), "challenge-1", "clear-bearer", NOW)
                .toString();
        assertThat(text).doesNotContain("clear-bearer").contains("REDACTED");
    }

    @Test
    void exchangeRequestRedactsTheBootstrap() {
        String text = new TeacherGitBootstrapExchangeRequest("clear-bootstrap",
                "3f1c2b4a-5d6e-4f70-8a9b-0c1d2e3f4a5b").toString();
        assertThat(text).doesNotContain("clear-bootstrap").contains("REDACTED");
    }

    @Test
    void commandInputRedactsTheBootstrap() {
        String text = new TeacherGitCloneCommandInput("clear-bootstrap", "https://practicos.example.test/exchange",
                "https://practicos.example.test/clone", "add-two-numbers-professor", NOW).toString();
        assertThat(text).doesNotContain("clear-bootstrap").contains("bootstrapCode=***");
    }
}
