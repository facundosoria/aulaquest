package ar.edu.utn.frc.tup.p4.sql.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptContext;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;
import ar.edu.utn.frc.tup.p4.sql.application.SqlAttemptService;
import ar.edu.utn.frc.tup.p4.sql.application.SqlExecutionPort;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFixtures;
import ar.edu.utn.frc.tup.p4.sql.application.SqlVisibleTables;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlGitAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;
import ar.edu.utn.frc.tup.p4.sqlcontract.SqlOperationInput;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

class SqlGitAttemptServiceTest {

    private static final String ATTEMPT = "attempt-1";

    private static final String STUDENT = "student-1";

    private static final UUID ORGANIZATION = UUID.randomUUID();

    private InlineAttemptService inlineAttempts;

    private SqlAttemptService sqlAttempts;

    private SqlVisibleTables visibleTables;

    private SqlProperties properties;

    private EngineStubDataResolver resolver;

    private SqlGitAttemptService service;

    private InlineGradingVersionEntity version;

    private AnswerKey key;

    @BeforeEach
    void setUp() {
        inlineAttempts = mock(InlineAttemptService.class);
        sqlAttempts = mock(SqlAttemptService.class);
        visibleTables = mock(SqlVisibleTables.class);
        resolver = mock(EngineStubDataResolver.class);
        StubEngineChallengeEntity stub = StubEngineChallengeEntity.builder().id("challenge-1").title("Joins").build();
        when(resolver.resolveBatch(any())).thenReturn(Map.of("challenge-1", stub));
        when(resolver.resolveFromBatchOrFallback(any(), any())).thenReturn(stub);
        properties = new SqlProperties(true, 4, 16, 5000, 3000, 10000, 300, 128, 200, 1000, 20000, 1000, 30, 8, 2);
        service = serviceWith(visibleTables);
        version = InlineGradingVersionEntity.builder().id(UUID.randomUUID()).source("-- starter").build();
        key = keyWithSource("queries/solution.sql");
    }

    private SqlGitAttemptService serviceWith(SqlVisibleTables tables) {
        return new SqlGitAttemptService(inlineAttempts, sqlAttempts, tables, properties, resolver);
    }

    private AttemptEntity attempt(AttemptAnswerSource source) {
        return attempt(source, ORGANIZATION);
    }

    private AttemptEntity attempt(AttemptAnswerSource source, UUID organizationId) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .statement("Join them").build();
        return AttemptEntity.builder().id(ATTEMPT).practicalChallenge(challenge).studentId(STUDENT)
                .inlineGradingVersionId(version.getId()).answerSource(source).organizationId(organizationId)
                .creationDatetime(Instant.now()).build();
    }

    private void context(AttemptEntity attempt, boolean open) {
        when(inlineAttempts.context(ATTEMPT, STUDENT, open)).thenReturn(new InlineAttemptContext(attempt, version, key));
    }

    private static AnswerKey keyWithSource(String source) {
        return new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.ALL_OR_NOTHING, source, List.of(), List.of(),
                SqlFixtures.key(SqlFixtures.QUERY_JOIN).sql());
    }

    @Test
    void theViewHasTheAnswerPathAndSourceButNoScriptRevisionOrKey() {
        context(attempt(AttemptAnswerSource.GIT), false);
        when(visibleTables.of(any(), any(), eq(ORGANIZATION))).thenReturn(List.of());

        SqlGitAttemptViewResponse view = service.view(ATTEMPT, STUDENT);

        assertThat(view.answerPath()).isEqualTo("queries/solution.sql");
        assertThat(view.answerSource()).isEqualTo("GIT");
        assertThat(view.starter()).isEqualTo("-- starter");
        assertThat(view.title()).isEqualTo("Joins");
        assertThat(view.statement()).isEqualTo("Join them");
        assertThat(view.engineVersion()).isEqualTo(SqlOperationInput.ENGINE_VERSION);
        assertThat(view.toString()).doesNotContain(key.sql().reference());
    }

    @Test
    void aKeyWithoutSourceReadsTheDefaultAnswerFileAtTheExerciseViewToo() {
        // The parser stores starter.sql for a key that names no file: it is the starting text, not the answer.
        key = keyWithSource("starter.sql");
        context(attempt(AttemptAnswerSource.GIT), false);
        when(visibleTables.of(any(), any(), eq(ORGANIZATION))).thenReturn(List.of());

        SqlGitAttemptViewResponse view = service.view(ATTEMPT, STUDENT);

        assertThat(view.answerPath()).isEqualTo(SqlAnswerPath.DEFAULT_SOURCE);
        assertThat(view.starter()).isEqualTo("-- starter");
    }

    @Test
    void aKeyWithTheLegacyJavaDefaultReadsTheDefaultAnswerFileInsteadOfFailing() {
        key = keyWithSource("src/main/java/ar/edu/utn/Main.java");
        context(attempt(AttemptAnswerSource.GIT), false);
        when(visibleTables.of(any(), any(), eq(ORGANIZATION))).thenReturn(List.of());

        SqlGitAttemptViewResponse view = service.view(ATTEMPT, STUDENT);

        assertThat(view.answerPath()).isEqualTo(SqlAnswerPath.DEFAULT_SOURCE);
        assertThat(view.starter()).isEqualTo("-- starter");
    }

    @Test
    void theViewResolvesTheVisibleTablesWithThePersistedOrganization() {
        context(attempt(AttemptAnswerSource.GIT), false);
        SqlExecutionPort port = mock(SqlExecutionPort.class);
        when(port.tables(eq(version.getId().toString()), any(), eq(ORGANIZATION))).thenReturn(List.of());
        SqlGitAttemptService realService = serviceWith(new SqlVisibleTables(port));

        realService.view(ATTEMPT, STUDENT);

        verify(port).tables(eq(version.getId().toString()), any(), eq(ORGANIZATION));
    }

    @Test
    void anAttemptWithoutAnOrganizationIsRefusedBeforeAnySandboxCall() {
        context(attempt(AttemptAnswerSource.GIT, null), false);
        SqlExecutionPort port = mock(SqlExecutionPort.class);
        SqlGitAttemptService realService = serviceWith(new SqlVisibleTables(port));

        assertThatThrownBy(() -> realService.view(ATTEMPT, STUDENT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("organization");

        verifyNoInteractions(port);
    }

    @Test
    void anAttemptThatKeepsItsAnswerInTheBrowserIsRefusedOnEveryDesktopRoute() {
        context(attempt(AttemptAnswerSource.INLINE), false);
        context(attempt(AttemptAnswerSource.INLINE), true);

        assertThatThrownBy(() -> service.view(ATTEMPT, STUDENT)).isInstanceOf(InlineAttemptConflictException.class);
        assertThatThrownBy(() -> service.run(ATTEMPT, STUDENT, "select 1"))
                .isInstanceOf(InlineAttemptConflictException.class);
        assertThatThrownBy(() -> service.cancel(ATTEMPT, STUDENT)).isInstanceOf(InlineAttemptConflictException.class);
        verify(sqlAttempts, never()).run(any(), any(), any());
        verify(sqlAttempts, never()).cancel(any(), any());
    }

    @Test
    void runsAndCancelsDelegateToTheTrialRunsOfTheBrowserFlow() {
        context(attempt(AttemptAnswerSource.GIT), true);
        context(attempt(AttemptAnswerSource.GIT), false);
        SqlRunResponse result = new SqlRunResponse(SqlRunResponse.ERROR, null, null, null, null, 0, null);
        when(sqlAttempts.run(ATTEMPT, STUDENT, "select 1")).thenReturn(result);

        assertThat(service.run(ATTEMPT, STUDENT, "select 1")).isSameAs(result);
        service.cancel(ATTEMPT, STUDENT);

        verify(sqlAttempts).cancel(ATTEMPT, STUDENT);
    }

    @Test
    void theOwnerIsCheckedByTheInlineContextBeforeAnythingElse() {
        when(inlineAttempts.context(ATTEMPT, "intruder", true))
                .thenThrow(new AttemptOwnerMismatchException("not the owner"));

        assertThatThrownBy(() -> service.run(ATTEMPT, "intruder", "select 1"))
                .isInstanceOf(AttemptOwnerMismatchException.class);
        verify(sqlAttempts, never()).run(any(), any(), any());
    }
}
