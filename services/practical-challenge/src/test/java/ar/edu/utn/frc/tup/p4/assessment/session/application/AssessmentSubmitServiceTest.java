package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionHeadUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionTooLargeException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.SubmitService;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AssessmentSubmitServiceTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String HEAD = "0123456789abcdef0123456789abcdef01234567";
    private static final Instant FROZEN_AT = Instant.parse("2026-10-09T12:00:00Z");
    private static final UUID SESSION_ID = UUID.randomUUID();

    private AttemptJpaRepository attempts;
    private WorkspaceService workspace;
    private SubmitService submits;
    private SessionEvents events;
    private AssessmentSubmitService service;
    private SessionPrincipal principal;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptJpaRepository.class);
        workspace = mock(WorkspaceService.class);
        submits = mock(SubmitService.class);
        events = mock(SessionEvents.class);
        service = new AssessmentSubmitService(attempts, workspace, submits, events, properties(true));
        principal = new SessionPrincipal(SESSION_ID, ATTEMPT_ID, "student-1", "key", "spki", Set.of(SessionScope.SUBMIT));
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(openAttempt()));
    }

    private static AssessmentProperties properties(boolean enabled) {
        return new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment", "inline:pepper", 10,
                Duration.ofHours(1), new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
                SessionPropertiesFixture.defaults(), enabled);
    }

    private static AttemptEntity openAttempt() {
        return AttemptEntity.builder().id(ATTEMPT_ID).studentId("student-1").build();
    }

    private static AttemptEntity frozenAttempt(String sha) {
        return AttemptEntity.builder().id(ATTEMPT_ID).studentId("student-1").submittedSha(sha)
                .submissionDatetime(FROZEN_AT).build();
    }

    private static AttemptEntity autoFrozenAttempt(String sha) {
        return AttemptEntity.builder().id(ATTEMPT_ID).studentId("student-1").submittedSha(sha)
                .submissionDatetime(FROZEN_AT).freezeMode(AttemptEntity.FREEZE_MODE_AUTO_DEADLINE).build();
    }

    @Test
    void refusesToSubmitWhileTheWorkspaceIsStillBeingPrepared() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID)
                .studentId("student-1")
                .provisioningStatus(ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING).build()));

        assertThatThrownBy(() -> service.submit(principal, ATTEMPT_ID))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotReadyException.class);
        verify(workspace, never()).resolveDeliveryHeadSha(any());
        verifyNoInteractions(submits);
    }

    private void stubHeadAndTree(List<WorkspaceFile> files) {
        when(workspace.resolveDeliveryHeadSha(ATTEMPT_ID)).thenReturn(Optional.of(HEAD));
        when(workspace.getFilesForAttempt(ATTEMPT_ID, HEAD)).thenReturn(files);
    }

    @Test
    void everyPhaseOfTheSubmitIsTimedSoTheSlowOneCanBeNamed() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("src/Main.java", "class Main {}"));
        stubHeadAndTree(files);
        when(submits.freezeDelivery(ATTEMPT_ID, HEAD)).thenReturn(FROZEN_AT);
        when(submits.dispatchFrozen(ATTEMPT_ID, files, FROZEN_AT)).thenReturn(AttemptExecutionResponse.builder()
                .attemptId(ATTEMPT_ID).status(EngineResultStatus.PARTIAL_PENDING).submissionDatetime(FROZEN_AT)
                .build());
        Logger logger = (Logger) LoggerFactory.getLogger(
                ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings.LOGGER_NAME);
        // El logger es compartido por toda la JVM: otro contexto Spring puede haberlo dejado en WARN.
        Level previousLevel = logger.getLevel();
        logger.setLevel(Level.INFO);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            service.submit(principal, ATTEMPT_ID);

            assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                    .anySatisfy(line -> assertThat(line).contains("flow=attempt_submit", "phase=resolve_head",
                            "subject=" + ATTEMPT_ID, "outcome=ok"))
                    .anySatisfy(line -> assertThat(line).contains("phase=read_files"))
                    .anySatisfy(line -> assertThat(line).contains("phase=freeze"))
                    .anySatisfy(line -> assertThat(line).contains("phase=dispatch"));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
        }
    }

    @Test
    void theAnswerCarriesTheBudgetFiguresOfAnAttemptWithBudgetAndNothingForOneWithout() {
        var reader = mock(ar.edu.utn.frc.tup.p4.assistant.application.AssistantBudgetReader.class);
        var figures = new ar.edu.utn.frc.tup.p4.assistant.application.AiBudget(3, 5, 80);
        AttemptEntity frozen = AttemptEntity.builder().id(ATTEMPT_ID).studentId("student-1").submittedSha(HEAD)
                .submissionDatetime(FROZEN_AT).assistantMaxTurns(5).build();
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(frozen));
        when(reader.of(frozen)).thenReturn(Optional.of(figures));
        service.setBudgets(reader);

        assertThat(service.submit(principal, ATTEMPT_ID).aiBudget()).isEqualTo(figures);

        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(frozenAttempt(HEAD)));
        when(reader.of(any(AttemptEntity.class))).thenReturn(Optional.empty());
        assertThat(service.submit(principal, ATTEMPT_ID).aiBudget()).isNull();
    }

    @Test
    void firstSubmitFreezesTheServerResolvedHeadAndDispatchesTheFilesOfThatSha() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("src/Main.java", "class Main {}"));
        stubHeadAndTree(files);
        when(submits.freezeDelivery(ATTEMPT_ID, HEAD)).thenReturn(FROZEN_AT);
        when(submits.dispatchFrozen(ATTEMPT_ID, files, FROZEN_AT)).thenReturn(AttemptExecutionResponse.builder()
                .attemptId(ATTEMPT_ID).status(EngineResultStatus.PARTIAL_PENDING).submissionDatetime(FROZEN_AT)
                .build());

        AssessmentSubmitResult result = service.submit(principal, ATTEMPT_ID);

        assertThat(result).isEqualTo(new AssessmentSubmitResult(ATTEMPT_ID, HEAD, "MANUAL", FROZEN_AT, false,
                "PARTIAL_PENDING"));
        InOrder order = inOrder(workspace, submits);
        order.verify(workspace).resolveDeliveryHeadSha(ATTEMPT_ID);
        order.verify(workspace).getFilesForAttempt(ATTEMPT_ID, HEAD);
        order.verify(submits).freezeDelivery(ATTEMPT_ID, HEAD);
        order.verify(submits).dispatchFrozen(ATTEMPT_ID, files, FROZEN_AT);
    }

    @Test
    void firstSubmitAppendsAttemptFrozenToTheSessionStreamOnce() {
        stubHeadAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        when(submits.freezeDelivery(ATTEMPT_ID, HEAD)).thenReturn(FROZEN_AT);
        when(submits.dispatchFrozen(eq(ATTEMPT_ID), anyList(), any())).thenReturn(AttemptExecutionResponse.builder()
                .status(EngineResultStatus.PARTIAL_PENDING).build());

        service.submit(principal, ATTEMPT_ID);

        verify(events).append(eq(SESSION_ID), eq(SessionEventTypes.ATTEMPT_FROZEN), anyMap());
    }

    @Test
    void aRepeatedCallReturnsTheExistingFreezeWithoutResolvingFreezingOrDispatching() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(frozenAttempt(HEAD)));

        AssessmentSubmitResult result = service.submit(principal, ATTEMPT_ID);

        assertThat(result).isEqualTo(new AssessmentSubmitResult(ATTEMPT_ID, HEAD, "MANUAL", FROZEN_AT, true, null));
        verifyNoInteractions(workspace, submits, events);
    }

    @Test
    void aSubmitAfterTheDeadlineFreezeReportsAutoDeadline() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(autoFrozenAttempt(HEAD)));

        AssessmentSubmitResult result = service.submit(principal, ATTEMPT_ID);

        assertThat(result).isEqualTo(new AssessmentSubmitResult(ATTEMPT_ID, HEAD, "AUTO_DEADLINE", FROZEN_AT, true,
                null));
        verifyNoInteractions(workspace, submits, events);
    }

    @Test
    void aSubmitThatLosesTheRaceToTheDeadlineJobReportsAutoDeadline() {
        stubHeadAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(openAttempt()),
                Optional.of(autoFrozenAttempt("winner")));
        when(submits.freezeDelivery(ATTEMPT_ID, HEAD)).thenThrow(new AttemptAlreadyExecutedException(ATTEMPT_ID));

        AssessmentSubmitResult result = service.submit(principal, ATTEMPT_ID);

        assertThat(result).isEqualTo(new AssessmentSubmitResult(ATTEMPT_ID, "winner", "AUTO_DEADLINE", FROZEN_AT,
                true, null));
        verify(submits, never()).dispatchFrozen(any(), any(), any());
        verifyNoInteractions(events);
    }

    @Test
    void aLostFreezeRaceReturnsTheWinnersFreezeAndNeverDispatches() {
        stubHeadAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(openAttempt()), Optional.of(frozenAttempt("winner")));
        when(submits.freezeDelivery(ATTEMPT_ID, HEAD)).thenThrow(new AttemptAlreadyExecutedException(ATTEMPT_ID));

        AssessmentSubmitResult result = service.submit(principal, ATTEMPT_ID);

        assertThat(result).isEqualTo(new AssessmentSubmitResult(ATTEMPT_ID, "winner", "MANUAL", FROZEN_AT, true,
                null));
        verify(submits, never()).dispatchFrozen(any(), any(), any());
        verifyNoInteractions(events);
    }

    @Test
    void aSandboxHandOverFailureLeavesTheAttemptFrozenAndIsReportedNotThrown() {
        stubHeadAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        when(submits.freezeDelivery(ATTEMPT_ID, HEAD)).thenReturn(FROZEN_AT);
        when(submits.dispatchFrozen(eq(ATTEMPT_ID), anyList(), any())).thenThrow(new IllegalStateException("boom"));

        AssessmentSubmitResult result = service.submit(principal, ATTEMPT_ID);

        assertThat(result.alreadyFrozen()).isFalse();
        assertThat(result.submittedSha()).isEqualTo(HEAD);
        assertThat(result.dispatchStatus()).isEqualTo(AssessmentSubmitResult.DISPATCH_FAILED);
    }

    @Test
    void aMissingHeadIsRejectedBeforeAnythingIsFrozen() {
        when(workspace.resolveDeliveryHeadSha(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.submit(principal, ATTEMPT_ID))
                .isInstanceOf(SubmissionHeadUnavailableException.class);

        verifyNoInteractions(submits, events);
    }

    @Test
    void anEmptyTreeAtTheHeadIsATransientReadFaultAndNothingIsFrozen() {
        stubHeadAndTree(List.of());

        assertThatThrownBy(() -> service.submit(principal, ATTEMPT_ID)).isInstanceOf(ProviderTransientException.class);

        verifyNoInteractions(submits, events);
    }

    @Test
    void aTreeWithTooManyFilesIsRejectedBeforeFreezing() {
        List<WorkspaceFile> files = new ArrayList<>();
        for (int i = 0; i <= AssessmentSubmitService.MAX_FILES; i++) {
            files.add(new WorkspaceFile("f" + i + ".txt", "x"));
        }
        stubHeadAndTree(files);

        assertThatThrownBy(() -> service.submit(principal, ATTEMPT_ID)).isInstanceOf(SubmissionTooLargeException.class);

        verifyNoInteractions(submits);
    }

    @Test
    void aTreeBeyondTheByteBudgetIsRejectedBeforeFreezing() {
        String big = "x".repeat((int) (AssessmentSubmitService.MAX_TOTAL_BYTES / 2) + 1);
        stubHeadAndTree(List.of(new WorkspaceFile("a.txt", big), new WorkspaceFile("b.txt", big)));

        assertThatThrownBy(() -> service.submit(principal, ATTEMPT_ID)).isInstanceOf(SubmissionTooLargeException.class);

        verifyNoInteractions(submits);
    }

    @Test
    void aSessionOfAnotherAttemptIsRefusedWithoutTouchingAnything() {
        assertThatThrownBy(() -> service.submit(principal, "other-attempt"))
                .isInstanceOf(AssessmentAccessDeniedException.class);

        verifyNoInteractions(workspace, submits, events, attempts);
    }

    @Test
    void aMissingAttemptIsRefusedAsAccessDenied() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.submit(principal, ATTEMPT_ID))
                .isInstanceOf(AssessmentAccessDeniedException.class);
    }

    @Test
    void theRouteFailsClosedWhileTheEnvironmentIsDisabled() {
        service = new AssessmentSubmitService(attempts, workspace, submits, events, properties(false));

        assertThatThrownBy(() -> service.submit(principal, ATTEMPT_ID)).isInstanceOf(AssessmentDisabledException.class);

        verifyNoInteractions(workspace, submits, events);
    }

    private static AttemptEntity sqlGitAttempt() {
        return AttemptEntity.builder().id(ATTEMPT_ID).studentId("student-1")
                .inlineGradingVersionId(UUID.randomUUID())
                .answerSource(ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource.GIT).build();
    }

    @Test
    void anSqlAttemptAnsweredInGitIsFrozenOnTheServerHeadWithoutReadingTheTreeOrDispatchingCode() {
        var sqlGit = mock(ar.edu.utn.frc.tup.p4.sql.git.SqlGitSubmissionService.class);
        service.setSqlGitSubmissions(sqlGit);
        AttemptEntity attempt = sqlGitAttempt();
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(workspace.resolveDeliveryHeadSha(ATTEMPT_ID)).thenReturn(Optional.of(HEAD));
        when(sqlGit.submit(attempt, HEAD)).thenReturn(FROZEN_AT);

        AssessmentSubmitResult result = service.submit(principal, ATTEMPT_ID);

        assertThat(result).isEqualTo(new AssessmentSubmitResult(ATTEMPT_ID, HEAD, "MANUAL", FROZEN_AT, false, null));
        verify(workspace, never()).getFilesForAttempt(any(), any());
        verifyNoInteractions(submits);
        verify(events).append(eq(SESSION_ID), eq(SessionEventTypes.ATTEMPT_FROZEN), anyMap());
    }

    @Test
    void anSqlSubmitThatLosesTheRaceAnswersTheExistingFreezeWithoutEventsOrASecondSnapshot() {
        var sqlGit = mock(ar.edu.utn.frc.tup.p4.sql.git.SqlGitSubmissionService.class);
        service.setSqlGitSubmissions(sqlGit);
        AttemptEntity attempt = sqlGitAttempt();
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt), Optional.of(frozenAttempt(HEAD)));
        when(workspace.resolveDeliveryHeadSha(ATTEMPT_ID)).thenReturn(Optional.of(HEAD));
        when(sqlGit.submit(attempt, HEAD)).thenThrow(new AttemptAlreadyExecutedException(ATTEMPT_ID));

        AssessmentSubmitResult result = service.submit(principal, ATTEMPT_ID);

        assertThat(result.alreadyFrozen()).isTrue();
        assertThat(result.submittedSha()).isEqualTo(HEAD);
        verify(events, never()).append(any(), any(), anyMap());
    }

    @Test
    void anSqlSubmitWithAnUnreachableRepositoryPropagatesSoNothingIsFrozen() {
        var sqlGit = mock(ar.edu.utn.frc.tup.p4.sql.git.SqlGitSubmissionService.class);
        service.setSqlGitSubmissions(sqlGit);
        AttemptEntity attempt = sqlGitAttempt();
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(workspace.resolveDeliveryHeadSha(ATTEMPT_ID)).thenReturn(Optional.of(HEAD));
        when(sqlGit.submit(attempt, HEAD)).thenThrow(new ProviderTransientException("down"));

        assertThatThrownBy(() -> service.submit(principal, ATTEMPT_ID)).isInstanceOf(ProviderTransientException.class);
        verify(events, never()).append(any(), any(), anyMap());
    }

    @Test
    void submitInLateWindowAnswersLate() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID)
                .studentId("student-1").deadline(FROZEN_AT.minusSeconds(3600)).build()));
        stubHeadAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        when(submits.freezeDelivery(ATTEMPT_ID, HEAD)).thenReturn(FROZEN_AT);
        when(submits.dispatchFrozen(eq(ATTEMPT_ID), anyList(), any())).thenReturn(AttemptExecutionResponse.builder()
                .status(EngineResultStatus.PARTIAL_PENDING).build());

        assertThat(service.submit(principal, ATTEMPT_ID).late()).isTrue();
    }

    @Test
    void submitBeforeDeadlineAnswersNotLate() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID)
                .studentId("student-1").deadline(FROZEN_AT.plusSeconds(3600)).build()));
        stubHeadAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        when(submits.freezeDelivery(ATTEMPT_ID, HEAD)).thenReturn(FROZEN_AT);
        when(submits.dispatchFrozen(eq(ATTEMPT_ID), anyList(), any())).thenReturn(AttemptExecutionResponse.builder()
                .status(EngineResultStatus.PARTIAL_PENDING).build());

        assertThat(service.submit(principal, ATTEMPT_ID).late()).isFalse();
    }

    @Test
    void aRepeatedCallOfALateDeliveryStillAnswersLate() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID)
                .studentId("student-1").submittedSha(HEAD).submissionDatetime(FROZEN_AT)
                .deadline(FROZEN_AT.minusSeconds(60)).build()));

        AssessmentSubmitResult result = service.submit(principal, ATTEMPT_ID);

        assertThat(result.alreadyFrozen()).isTrue();
        assertThat(result.late()).isTrue();
    }
}
