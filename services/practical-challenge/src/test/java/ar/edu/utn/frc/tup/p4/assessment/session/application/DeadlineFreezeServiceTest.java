package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineFreezeService.Outcome;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.engine.feedback.PlatformDefaultLanguageProvider;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptBranchHeadResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** SES-015: the choice of what the deadline job freezes, with a fixed clock and every port mocked. */
class DeadlineFreezeServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-09T12:00:00Z");
    private static final Instant DEADLINE = NOW.minus(Duration.ofMinutes(1));
    private static final String ID = "attempt-1";

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final AttemptDeadlinePort deadlines = mock(AttemptDeadlinePort.class, org.mockito.Mockito.CALLS_REAL_METHODS);
    private final AttemptTemplateBindingJpaRepository bindings = mock(AttemptTemplateBindingJpaRepository.class);
    private final AttemptBranchHeadResolver heads = mock(AttemptBranchHeadResolver.class);
    private final AttemptFreezeService freezes = mock(AttemptFreezeService.class);
    private final AttemptFrozenEvents events = mock(AttemptFrozenEvents.class);
    private final DeadlineEvaluationDispatcher dispatcher = mock(DeadlineEvaluationDispatcher.class);
    private final DeadlineFreezeService service = new DeadlineFreezeService(attempts, deadlines, bindings, heads,
            freezes, events, dispatcher);

    @BeforeEach
    void setUp() {
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(attempt(null)));
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(DEADLINE));
        when(bindings.findById(ID)).thenReturn(Optional.empty());
    }

    private static AttemptEntity attempt(String cachedHead) {
        return AttemptEntity.builder().id(ID).studentId("student").headSha(cachedHead).build();
    }

    @Test
    void nothingIsDoneForAnUnknownAttempt() {
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.empty());

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.NOT_FOUND);
        verifyNoInteractions(freezes);
    }

    @Test
    void anAttemptNotYetDueIsLeftOpenWithoutTouchingTheProvider() {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.plusSeconds(1)));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.NOT_DUE);
        verifyNoInteractions(heads, freezes, dispatcher);
    }

    @Test
    void anUnlimitedAttemptIsNeverDue() {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.empty());

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.NOT_DUE);
        verifyNoInteractions(heads, freezes, dispatcher);
    }

    @Test
    void anAttemptWhoseWorkspaceIsStillBeingPreparedIsSkippedByTheDeadlineFreeze() {
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ID)
                .studentId("student")
                .provisioningStatus(ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING).build()));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.NOT_READY);
        verifyNoInteractions(heads, freezes, dispatcher, events);
    }

    @Test
    void anOverdueAttemptWhoseWorkspaceFailedIsClosedWithoutDeliveryAndWithoutReadingTheProvider() {
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(failedAttempt()));
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);
        verify(freezes).freezeAtDeadline(ID, null, "NO_COMMIT", NOW);
        verify(events).appendDeadlineFreeze(ID, null);
        verifyNoInteractions(heads, dispatcher);
    }

    @Test
    void thePlatformLanguageIsWarmedOutsideTheTransactionBeforeTheLockedFreeze() {
        UUID organizationId = UUID.randomUUID();
        AttemptEntity overdue = AttemptEntity.builder().id(ID).studentId("student").organizationId(organizationId)
                .provisioningStatus(ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.FAILED).build();
        PlatformDefaultLanguageProvider languages = mock(PlatformDefaultLanguageProvider.class);
        service.setPlatformDefaultLanguage(languages);
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(overdue));
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);

        InOrder order = inOrder(languages, freezes);
        order.verify(languages).warm(organizationId);
        order.verify(freezes).freezeAtDeadline(ID, null, "NO_COMMIT", NOW);
    }

    @Test
    void aFailedWorkspaceBeforeTheDeadlineIsLeftOpen() {
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(failedAttempt()));
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.plusSeconds(1)));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.NOT_DUE);
        verifyNoInteractions(heads, freezes, dispatcher, events);
    }

    private static AttemptEntity failedAttempt() {
        return AttemptEntity.builder().id(ID).studentId("student")
                .provisioningStatus(ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.FAILED).build();
    }

    @Test
    void theDeadlineInstantItselfIsDue() {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW));
        when(heads.resolveHead(ID)).thenReturn(Optional.of("head-1"));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);
    }

    @Test
    void anAttemptSubmittedBeforeTheDeadlineIsNeverFrozenAgain() {
        AttemptEntity submitted = attempt(null);
        submitted.recordSubmission("submitted-sha");
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(submitted));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.ALREADY_FROZEN);
        verifyNoInteractions(heads, freezes, dispatcher, events);
    }

    @Test
    void theHeadReadFromTheProviderIsFrozenEventedAndDispatched() {
        when(heads.resolveHead(ID)).thenReturn(Optional.of("provider-head"));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);

        verify(freezes).freezeAtDeadline(ID, "provider-head", "PROVIDER_HEAD", DEADLINE);
        verify(events).appendDeadlineFreeze(ID, "provider-head");
        verify(dispatcher).dispatch(ID, "provider-head", DEADLINE);
    }

    @Test
    void theProviderHeadWinsOverTheCachedOne() {
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(attempt("stale-cached")));
        when(heads.resolveHead(ID)).thenReturn(Optional.of("provider-head"));

        service.freezeIfDue(ID, NOW);

        verify(freezes).freezeAtDeadline(ID, "provider-head", "PROVIDER_HEAD", DEADLINE);
    }

    @Test
    void whenTheProviderFailsNothingIsFrozenAndTheCachedHeadIsNeverUsed() {
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(attempt("cached-head")));
        when(heads.resolveHead(ID)).thenThrow(new ProviderTransientException("down"));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.HEAD_UNAVAILABLE);

        verifyNoInteractions(freezes, events, dispatcher);
    }

    @Test
    void aConfigurationFailureAlsoLeavesTheAttemptOpenForTheNextSweep() {
        when(heads.resolveHead(ID)).thenThrow(new WorkspaceNotConfiguredException("not configured"));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.HEAD_UNAVAILABLE);

        verifyNoInteractions(freezes, events, dispatcher);
    }

    @Test
    void anAttemptWhoseHeadFailedIsFrozenOnceTheProviderAnswers() {
        when(heads.resolveHead(ID)).thenThrow(new ProviderTransientException("down"))
                .thenReturn(Optional.of("provider-head"));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.HEAD_UNAVAILABLE);
        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);

        verify(freezes).freezeAtDeadline(ID, "provider-head", "PROVIDER_HEAD", DEADLINE);
    }

    @Test
    void aBranchWithoutCommitsClosesWithoutADelivery() {
        when(heads.resolveHead(ID)).thenReturn(Optional.empty());

        service.freezeIfDue(ID, NOW);

        verify(freezes).freezeAtDeadline(ID, null, "NO_COMMIT", DEADLINE);
        verifyNoInteractions(dispatcher);
    }

    @Test
    void aHeadEqualToTheBaseCommitIsNoDelivery() {
        AttemptTemplateBindingEntity binding = mock(AttemptTemplateBindingEntity.class);
        when(binding.getWorkspaceCommitSha()).thenReturn("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        when(bindings.findById(ID)).thenReturn(Optional.of(binding));
        when(heads.resolveHead(ID)).thenReturn(Optional.of("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));

        service.freezeIfDue(ID, NOW);

        verify(freezes).freezeAtDeadline(ID, null, "NO_COMMIT", DEADLINE);
        verifyNoInteractions(dispatcher);
    }

    @Test
    void losingTheRaceAgainstASubmitDoesNothingMore() {
        when(heads.resolveHead(ID)).thenReturn(Optional.of("provider-head"));
        doThrow(new AttemptAlreadyExecutedException(ID)).when(freezes)
                .freezeAtDeadline(eq(ID), any(), any(), any());

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.ALREADY_FROZEN);

        verify(events, never()).appendDeadlineFreeze(any(), any());
        verifyNoInteractions(dispatcher);
    }

    @Test
    void aVpcrAttemptIsFrozenWithoutInlineGradingOrGit() {
        InlineAttemptService inline = mock(InlineAttemptService.class);
        service.setInlineAttempts(inline);
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ID)
                .studentId("student")
                .practicalChallenge(challenge("java-virtual-code-review-v1"))
                .vpcrContentVersionId(java.util.UUID.randomUUID())
                .build()));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);

        verify(freezes).freezeAtDeadline(ID, null, "NO_COMMIT", DEADLINE);
        verify(events).appendDeadlineFreeze(ID, null);
        verifyNoInteractions(heads, dispatcher, inline);
    }

    @Test
    void anInlineAttemptIsClosedWithItsLastAutosaveWithoutReadingTheProvider() {
        InlineAttemptService inline = mock(InlineAttemptService.class);
        service.setInlineAttempts(inline);
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ID).studentId("student")
                .inlineGradingVersionId(java.util.UUID.randomUUID()).build()));
        when(inline.closeAtDeadline(ID, DEADLINE)).thenReturn(true, false);

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);
        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.ALREADY_FROZEN);
        verifyNoInteractions(heads, freezes, dispatcher, events);
    }

    private static PracticalChallengeEntity challenge(String typeId) {
        return PracticalChallengeEntity.builder()
                .challengeType(ChallengeTypeEntity.builder().id(typeId).build())
                .build();
    }

    private static AttemptEntity sqlGitAttempt() {
        return AttemptEntity.builder().id(ID).studentId("student").inlineGradingVersionId(java.util.UUID.randomUUID())
                .answerSource(ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource.GIT).build();
    }

    @Test
    void anSqlAttemptAnsweredInGitIsFrozenOnItsLastSavedCommitAndNeverDispatchedAsCode() {
        var sqlGit = mock(ar.edu.utn.frc.tup.p4.sql.git.SqlGitSubmissionService.class);
        service.setSqlGitSubmissions(sqlGit);
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(sqlGitAttempt()));
        when(heads.resolveHead(ID)).thenReturn(Optional.of("a".repeat(40)));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);

        verify(sqlGit).closeAtDeadline(any(), eq("a".repeat(40)), eq("PROVIDER_HEAD"), eq(DEADLINE));
        verify(events).appendDeadlineFreeze(ID, "a".repeat(40));
        verifyNoInteractions(freezes, dispatcher);
    }

    @Test
    void anSqlAttemptWithoutACommitIsClosedEmptyAndANotYetUnreachableProviderIsRetried() {
        var sqlGit = mock(ar.edu.utn.frc.tup.p4.sql.git.SqlGitSubmissionService.class);
        service.setSqlGitSubmissions(sqlGit);
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(sqlGitAttempt()));
        when(heads.resolveHead(ID)).thenReturn(Optional.empty());

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);
        verify(sqlGit).closeAtDeadline(any(), eq(null), eq("NO_COMMIT"), eq(DEADLINE));

        doThrow(new ProviderTransientException("down")).when(sqlGit).closeAtDeadline(any(), any(), any(), any());
        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.HEAD_UNAVAILABLE);
    }

    @Test
    void anSqlAttemptWhoseHeadCannotBeReadStaysOpenAndOneAlreadyFrozenIsReported() {
        var sqlGit = mock(ar.edu.utn.frc.tup.p4.sql.git.SqlGitSubmissionService.class);
        service.setSqlGitSubmissions(sqlGit);
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(sqlGitAttempt()));
        when(heads.resolveHead(ID)).thenThrow(new ProviderTransientException("down"));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.HEAD_UNAVAILABLE);
        verifyNoInteractions(sqlGit);

        org.mockito.Mockito.doReturn(Optional.of("a".repeat(40))).when(heads).resolveHead(ID);
        doThrow(new AttemptAlreadyExecutedException(ID)).when(sqlGit).closeAtDeadline(any(), any(), any(), any());
        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.ALREADY_FROZEN);
    }

    @Test
    void markLateAttemptIsNotDueAtAcademicDeadline() {
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ID)
                .studentId("student").deadline(DEADLINE).lateCloseAt(NOW.plus(Duration.ofHours(1))).build()));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.NOT_DUE);
        verifyNoInteractions(heads, freezes, dispatcher, events);
    }

    @Test
    void markLateAttemptFreezesAtLateCloseWithSubmittedAtLateClose() {
        Instant lateClose = NOW.minusSeconds(6);
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ID)
                .studentId("student").deadline(DEADLINE).lateCloseAt(lateClose).build()));
        when(heads.resolveHead(ID)).thenReturn(Optional.of("provider-head"));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);

        verify(freezes).freezeAtDeadline(ID, "provider-head", "PROVIDER_HEAD", lateClose);
        verify(dispatcher).dispatch(ID, "provider-head", lateClose);
    }

    @Test
    void deadlineFreezeRecordsSubmittedAtTheDeadlineNotTheSweepTime() {
        when(heads.resolveHead(ID)).thenReturn(Optional.of("provider-head"));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);

        verify(freezes).freezeAtDeadline(ID, "provider-head", "PROVIDER_HEAD", DEADLINE);
    }

    @Test
    void closePolicyFreezesWithoutDeliveryOrDispatch() {
        AttemptEntity closing = AttemptEntity.builder().id(ID).studentId("student").deadline(DEADLINE).build();
        closing.recordTimeLimitPolicy(AttemptEntity.TIME_LIMIT_CLOSE, null, Duration.ofMinutes(10));
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(closing));
        when(heads.resolveHead(ID)).thenReturn(Optional.of("provider-head"));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);

        verify(freezes).closeWithoutDeliveryAtLimit(ID, DEADLINE);
        verify(freezes, never()).freezeAtDeadline(any(), any(), any(), any());
        verify(events).appendDeadlineFreeze(ID, null);
        verifyNoInteractions(dispatcher, heads);
    }

    @Test
    void closePolicyLosingTheRaceAgainstASubmitIsAlreadyFrozen() {
        AttemptEntity closing = AttemptEntity.builder().id(ID).studentId("student").deadline(DEADLINE).build();
        closing.recordTimeLimitPolicy(AttemptEntity.TIME_LIMIT_CLOSE, null, Duration.ofMinutes(10));
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(closing));
        doThrow(new AttemptAlreadyExecutedException(ID)).when(freezes).closeWithoutDeliveryAtLimit(ID, DEADLINE);

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.ALREADY_FROZEN);
        verifyNoInteractions(events, dispatcher);
    }

    @Test
    void lateFreezeAfterManualSubmitIsAlreadyFrozen() {
        AttemptEntity submitted = AttemptEntity.builder().id(ID).studentId("student").deadline(DEADLINE)
                .lateCloseAt(NOW.minusSeconds(1)).build();
        submitted.recordSubmission("manual-sha");
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(submitted));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.ALREADY_FROZEN);
        assertThat(submitted.getSubmittedSha()).isEqualTo("manual-sha");
        verifyNoInteractions(heads, freezes, dispatcher, events);
    }

    @Test
    void closePolicyWithAFailedWorkspaceClosesWithoutPublishingTheDelivery() {
        AttemptEntity failed = AttemptEntity.builder().id(ID).studentId("student").deadline(DEADLINE)
                .provisioningStatus(ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.FAILED).build();
        failed.recordTimeLimitPolicy(AttemptEntity.TIME_LIMIT_CLOSE, null, Duration.ofMinutes(10));
        when(attempts.findByIdWithChallengeType(ID)).thenReturn(Optional.of(failed));

        assertThat(service.freezeIfDue(ID, NOW)).isEqualTo(Outcome.FROZEN);

        verify(freezes).closeWithoutDeliveryAtLimit(ID, DEADLINE);
        verify(freezes, never()).freezeAtDeadline(any(), any(), any(), any());
        verifyNoInteractions(heads, dispatcher);
    }
}
