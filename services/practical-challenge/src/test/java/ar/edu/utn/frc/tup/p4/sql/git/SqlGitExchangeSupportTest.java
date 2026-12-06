package ar.edu.utn.frc.tup.p4.sql.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.RuntimeImagePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

class SqlGitExchangeSupportTest {

    private static final String IMAGE = "registro.example.invalid/aulaquest/sandbox-sql-h2@sha256:" + "a".repeat(64);

    private final RuntimeImagePort runtimeImage = mock(RuntimeImagePort.class);

    private final AttemptEntity attempt = mock(AttemptEntity.class);

    private SqlGitExchangeSupport support;

    @BeforeEach
    void wiresTheSupport() {
        support = new SqlGitExchangeSupport(mock(InlineGradingVersionService.class));
        support.setRuntimeImage(runtimeImage);
    }

    @Test
    void addsThePinnedRunnerImageOnlyWhenTheDeploymentConfiguresOne() {
        when(runtimeImage.runtimeImage(ProgrammingLanguage.SQL)).thenReturn(Optional.of(IMAGE));

        Map<String, Object> stack = support.stackOf(attempt);

        assertThat(stack).containsEntry("schema_version", 1);
        assertThat(stack).containsEntry("toolchains", List.of());
        assertThat(stack).containsEntry("runner_images",
                List.of(Map.of("name", "sql", "image", IMAGE)));
    }

    @Test
    void omitsTheRunnerImageWhenTheDeploymentDoesNotConfigureOne() {
        when(runtimeImage.runtimeImage(ProgrammingLanguage.SQL)).thenReturn(Optional.empty());

        assertThat(support.stackOf(attempt)).doesNotContainKey("runner_images");
        assertThat(support.stackOf(attempt)).containsEntry("toolchains", List.of());
    }

    @Test
    void omitsTheRunnerImageWhenThereIsNoRuntimeImagePort() {
        support.setRuntimeImage(null);

        assertThat(support.stackOf(attempt)).doesNotContainKey("runner_images");
    }

    @Test
    void acceptsARegistryPortAndATagBeforeTheDigest() {
        when(runtimeImage.runtimeImage(ProgrammingLanguage.SQL))
                .thenReturn(Optional.of("localhost:5000/sql-runner:2.0@sha256:" + "b".repeat(64)));

        assertThat(support.stackOf(attempt)).containsEntry("runner_images",
                List.of(Map.of("name", "sql", "image", "localhost:5000/sql-runner:2.0@sha256:" + "b".repeat(64))));
    }

    @Test
    void refusesAnImageThatStartsWithACliFlag() {
        when(runtimeImage.runtimeImage(ProgrammingLanguage.SQL))
                .thenReturn(Optional.of("-rm@sha256:" + "c".repeat(64)));

        assertThatThrownBy(() -> support.stackOf(attempt))
                .isInstanceOf(AssessmentMisconfiguredException.class)
                .hasMessageContaining(SqlGitExchangeSupport.SQL_IMAGE_SETTING);
    }

    @Test
    void refusesAnImageThatIsNotPinnedByDigest() {
        when(runtimeImage.runtimeImage(ProgrammingLanguage.SQL))
                .thenReturn(Optional.of("registro.example.invalid/aulaquest/sandbox-sql-h2:latest"));

        assertThatThrownBy(() -> support.stackOf(attempt))
                .isInstanceOf(AssessmentMisconfiguredException.class)
                .hasMessageContaining(SqlGitExchangeSupport.SQL_IMAGE_SETTING);
    }
}
