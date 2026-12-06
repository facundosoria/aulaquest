package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.model.PublicationJournal;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.GradingPlanModeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.IncompleteChallengeException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/**
 * With the publication revision gate enabled, the manual, reconciliation and event publication
 * paths all stay closed until the gate accepts the draft, and none of them reaches the network.
 */
@SuppressWarnings("PMD.CommentSize")
class ChallengeLifecyclePublicationRevisionTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-14T10:00:00Z"), ZoneOffset.UTC);
    private static final UUID ID = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000001");
    private static final LocalDateTime RETRY_AT = LocalDateTime.of(2026, 10, 14, 10, 5);

    private ChallengeRepository challenges;
    private ContentConfirmation content;
    private PublicationRevisionGate gate;
    private GatewayPracticalChallengeClient practical;
    private ChallengeVersionEntity version;
    private ChallengeLifecycle lifecycle;
    private ChallengeAccess access;
    private ChallengeEntity draft;
    private CurrentUser editor;

    @BeforeEach
    void setUp() {
        challenges = mock(ChallengeRepository.class);
        AcademicVersions versions = mock(AcademicVersions.class);
        content = mock(ContentConfirmation.class);
        access = mock(ChallengeAccess.class);
        gate = mock(PublicationRevisionGate.class);
        practical = mock(GatewayPracticalChallengeClient.class);
        ChallengePublicationTransactions transactions = new ChallengePublicationTransactions(challenges, versions,
                content, access, mock(ChallengeArchivedOutbox.class), mock(ChallengePublishedOutbox.class),
                mock(GatewayTheoreticalChallengeClient.class), gate, CLOCK);
        lifecycle = new ChallengeLifecycle(challenges, versions, mock(DefinitionValidation.class),
                practical, CLOCK, mock(ChallengeDraftTransactions.class),
                mock(ChallengeCreationIdempotencyService.class), mock(CourseAccessClient.class), transactions);
        editor = new CurrentUser(UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);
        draft = ChallengeEntity.builder().id(ID).authorId(editor.id()).type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.DRAFT).currentVersion(1).createdAt(LocalDateTime.now()).build();
        version = ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(ID)
                .versionNumber(1).title("T").description("D").difficulty(ChallengeDifficulty.BASIC).retries(1)
                .approvalThreshold(50).contentReference("ref").build();
        when(versions.current(draft)).thenReturn(version);
        when(challenges.findById(ID)).thenReturn(Optional.of(draft));
        when(access.findForUpdateIfPresent(ID)).thenReturn(Optional.of(draft));
        when(access.writableForUpdate(ID, editor)).thenReturn(draft);
        when(gate.enabled()).thenReturn(true);
    }

    private void gateRefuses() {
        doThrow(new IncompleteChallengeException("Practical publication has not been frozen with Tema 05"))
                .when(gate).requireFrozen(any(), any());
    }

    @Test
    @DisplayName("manual publication is refused without a confirmed freeze and makes no network call")
    void manualPathFailsClosed() {
        gateRefuses();

        assertThatThrownBy(() -> lifecycle.status(ID, "PUBLISHED", null, editor))
                .isInstanceOf(IncompleteChallengeException.class);

        assertThat(draft.getStatus()).isEqualTo(ChallengeStatus.DRAFT);
        verifyNoInteractions(content);
        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("reconciliation publication stays a draft and is rescheduled, with no network call")
    void reconciliationPathFailsClosed() {
        gateRefuses();

        assertThat(lifecycle.publishDue(ID, RETRY_AT)).isFalse();

        assertThat(draft.getStatus()).isEqualTo(ChallengeStatus.DRAFT);
        assertThat(draft.getOpeningRetryAt()).isEqualTo(RETRY_AT);
        verifyNoInteractions(content);
    }

    @Test
    @DisplayName("the content-event publication path no longer publishes on its own")
    void eventPathFailsClosed() {
        gateRefuses();

        assertThat(lifecycle.publishConfirmedDraft(ID)).isFalse();

        assertThat(draft.getStatus()).isEqualTo(ChallengeStatus.DRAFT);
        verifyNoInteractions(content);
        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("all three paths publish once the gate accepts the draft, still without a network call")
    void pathsPublishWhenGateAccepts() {
        assertThat(lifecycle.publishConfirmedDraft(ID)).isTrue();
        assertThat(draft.getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);

        draft.setStatus(ChallengeStatus.DRAFT);
        assertThat(lifecycle.publishDue(ID, RETRY_AT)).isTrue();

        draft.setStatus(ChallengeStatus.DRAFT);
        assertThat(lifecycle.status(ID, "PUBLISHED", null, editor).status()).isEqualTo("PUBLISHED");

        verifyNoInteractions(content);
    }

    private PublicationJournal freeze(PublicationRevisionStatus status) {
        return new PublicationJournal(UUID.randomUUID(), ID, UUID.randomUUID(), status, "digest", null, null, null);
    }

    @Test
    @DisplayName("publishing pins exactly the freeze recorded for the published draft")
    void publishingPinsTheMatchedFreeze() {
        PublicationJournal confirmed = freeze(PublicationRevisionStatus.CONFIRMED);
        when(gate.requireFrozen(any(), any())).thenReturn(Optional.of(confirmed));

        assertThat(lifecycle.status(ID, "PUBLISHED", null, editor).status()).isEqualTo("PUBLISHED");

        verify(gate).pin(confirmed);
        verify(content).recordFreezeConfirmation(ID);
        verifyNoMoreInteractions(content);
    }

    @Test
    @DisplayName("a v1 legacy draft keeps the legacy content check and is neither published nor pinned without content")
    void legacyDraftKeepsTheContentCheck() {
        PublicationJournal legacy = freeze(PublicationRevisionStatus.LEGACY_DRAFT);
        when(gate.requireFrozen(any(), any())).thenReturn(Optional.of(legacy));
        when(content.confirmPracticalIfAvailable(ID)).thenReturn(false);

        assertThatThrownBy(() -> lifecycle.status(ID, "PUBLISHED", null, editor))
                .isInstanceOf(IncompleteChallengeException.class)
                .hasMessage("Practical content has not been confirmed by Tema 05");
        assertThat(draft.getStatus()).isEqualTo(ChallengeStatus.DRAFT);
        verify(gate, never()).pin(any());

        when(content.confirmPracticalIfAvailable(ID)).thenReturn(true);
        assertThat(lifecycle.publishDue(ID, RETRY_AT)).isTrue();
        verify(gate).pin(legacy);
        verify(content, never()).recordFreezeConfirmation(any());
    }

    @Test
    @DisplayName("a refused publication registers no content receipt")
    void refusedPublicationRegistersNoReceipt() {
        gateRefuses();

        assertThatThrownBy(() -> lifecycle.status(ID, "PUBLISHED", null, editor))
                .isInstanceOf(IncompleteChallengeException.class);

        verify(content, never()).recordFreezeConfirmation(any());
    }

    @Test
    @DisplayName("a MIXED practical challenge with an active grading plan is refused with its own error")
    void mixedChallengeWithAnActivePlanIsRefused() {
        version.setGradingMode(GradingMode.MIXED);
        when(practical.hasActiveGradingPlan(ID, draft.getOrganizationId())).thenReturn(true);

        assertThatThrownBy(() -> lifecycle.status(ID, "PUBLISHED", null, editor))
                .isInstanceOf(GradingPlanModeConflictException.class)
                .hasMessageContaining("automatic grading mode");
        assertThat(draft.getStatus()).isEqualTo(ChallengeStatus.DRAFT);
        assertThat(lifecycle.publishDue(ID, RETRY_AT)).isFalse();
    }

    @Test
    @DisplayName("an AUTOMATIC challenge never asks Tema 05 about its plan, and a MIXED one without plan publishes")
    void automaticOrPlanlessChallengesPublish() {
        version.setGradingMode(GradingMode.AUTOMATIC);
        assertThat(lifecycle.status(ID, "PUBLISHED", null, editor).status()).isEqualTo("PUBLISHED");
        verify(practical, never()).hasActiveGradingPlan(any(), any());

        draft.setStatus(ChallengeStatus.DRAFT);
        version.setGradingMode(GradingMode.MIXED);
        when(practical.hasActiveGradingPlan(any(), any())).thenReturn(false);
        assertThat(lifecycle.status(ID, "PUBLISHED", null, editor).status()).isEqualTo("PUBLISHED");
    }

    @Test
    @DisplayName("the manual path reads the grading plan before taking the challenge lock")
    void manualPathReadsThePlanBeforeTheLock() {
        version.setGradingMode(GradingMode.MIXED);
        when(practical.hasActiveGradingPlan(ID, draft.getOrganizationId())).thenReturn(false);

        lifecycle.status(ID, "PUBLISHED", null, editor);

        InOrder order = inOrder(practical, access);
        order.verify(practical).hasActiveGradingPlan(ID, draft.getOrganizationId());
        order.verify(access).writableForUpdate(ID, editor);
    }

    @Test
    @DisplayName("the reconciliation path reads the grading plan before taking the challenge lock")
    void reconciliationPathReadsThePlanBeforeTheLock() {
        version.setGradingMode(GradingMode.MIXED);
        when(practical.hasActiveGradingPlan(ID, draft.getOrganizationId())).thenReturn(false);

        assertThat(lifecycle.publishDue(ID, RETRY_AT)).isTrue();

        InOrder order = inOrder(practical, access);
        order.verify(practical).hasActiveGradingPlan(ID, draft.getOrganizationId());
        order.verify(access).findForUpdateIfPresent(ID);
    }

    @Test
    @DisplayName("the content-event path reads the grading plan before taking the challenge lock")
    void eventPathReadsThePlanBeforeTheLock() {
        version.setGradingMode(GradingMode.MIXED);
        when(practical.hasActiveGradingPlan(ID, draft.getOrganizationId())).thenReturn(false);

        assertThat(lifecycle.publishConfirmedDraft(ID)).isTrue();

        InOrder order = inOrder(practical, access);
        order.verify(practical).hasActiveGradingPlan(ID, draft.getOrganizationId());
        order.verify(access).findForUpdateIfPresent(ID);
    }

    @Test
    @DisplayName("automatic sweeps never ask Tema 05 about the plan")
    void automaticSweepsNeverReadThePlan() {
        version.setGradingMode(GradingMode.AUTOMATIC);

        assertThat(lifecycle.publishDue(ID, RETRY_AT)).isTrue();
        draft.setStatus(ChallengeStatus.DRAFT);
        assertThat(lifecycle.publishConfirmedDraft(ID)).isTrue();

        verify(practical, never()).hasActiveGradingPlan(any(), any());
    }
}
