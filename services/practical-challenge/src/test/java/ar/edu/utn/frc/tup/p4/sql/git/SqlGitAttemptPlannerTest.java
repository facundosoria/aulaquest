package ar.edu.utn.frc.tup.p4.sql.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

class SqlGitAttemptPlannerTest {

    private static final String SHA = "a".repeat(40);

    private InlineGradingVersionService versions;

    private PracticalChallengeEntity challenge;

    private InlineGradingVersionEntity version;

    @BeforeEach
    void setUp() {
        versions = mock(InlineGradingVersionService.class);
        challenge = PracticalChallengeEntity.builder().id("challenge-1").sanitizedTemplateCommitSha(SHA).build();
        version = InlineGradingVersionEntity.builder().id(UUID.randomUUID()).templateCommitSha(SHA).build();
        when(versions.resolve(challenge, ChallengeType.SQL_QUERY)).thenReturn(version);
    }

    private SqlGitAttemptPlanner planner(boolean enabled) {
        return new SqlGitAttemptPlanner(new SqlGitAnswersFeature(enabled), versions);
    }

    private void keyWithSource(String source) {
        when(versions.answerKey(version)).thenReturn(
                new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.ALL_OR_NOTHING, source, List.of(), List.of()));
    }

    @Test
    void withTheSwitchOffTheAttemptStaysInlineWithoutReadingAnything() {
        assertThat(planner(false).bindingFor(challenge, ChallengeType.SQL_QUERY)).isEmpty();

        verify(versions, never()).resolve(challenge, ChallengeType.SQL_QUERY);
    }

    @Test
    void otherInlineTypesStayInlineEvenWithTheSwitchOn() {
        assertThat(planner(true).bindingFor(challenge, ChallengeType.BUG_HUNTING)).isEmpty();
        assertThat(planner(true).bindingFor(challenge, ChallengeType.CODE_COMPLETION)).isEmpty();
    }

    @Test
    void aKeyWithoutSourceBindsTheDefaultAnswerFile() {
        keyWithSource(null);

        assertThat(planner(true).bindingFor(challenge, ChallengeType.SQL_QUERY))
                .contains(new SqlGitBinding(version.getId(), SqlAnswerPath.DEFAULT_SOURCE));
    }

    @Test
    void theLegacyStarterPathBindsTheDefaultAnswerFile() {
        keyWithSource("starter.sql");

        assertThat(planner(true).bindingFor(challenge, ChallengeType.SQL_QUERY))
                .contains(new SqlGitBinding(version.getId(), SqlAnswerPath.DEFAULT_SOURCE));
    }

    @Test
    void aDeclaredSqlSourceBindsTheVersionAndItsPath() {
        keyWithSource("solution.sql");

        assertThat(planner(true).bindingFor(challenge, ChallengeType.SQL_QUERY))
                .contains(new SqlGitBinding(version.getId(), "solution.sql"));
    }

    @Test
    void aDeclaredButInvalidSourceIsAContentErrorNeverASilentDefault() {
        keyWithSource("../solution.sql");

        assertThatThrownBy(() -> planner(true).bindingFor(challenge, ChallengeType.SQL_QUERY))
                .isInstanceOf(InlineAttemptConflictException.class);
    }

    @Test
    void theKeyMustBelongToTheCertifiedTemplateCommit() {
        keyWithSource("solution.sql");
        challenge = PracticalChallengeEntity.builder().id("challenge-1").sanitizedTemplateCommitSha("b".repeat(40))
                .build();
        when(versions.resolve(challenge, ChallengeType.SQL_QUERY)).thenReturn(version);

        assertThatThrownBy(() -> planner(true).bindingFor(challenge, ChallengeType.SQL_QUERY))
                .isInstanceOf(InlineAttemptConflictException.class);
    }
}
