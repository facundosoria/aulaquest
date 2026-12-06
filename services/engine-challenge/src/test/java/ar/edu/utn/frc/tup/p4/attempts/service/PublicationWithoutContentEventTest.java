package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.model.AttemptTarget;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptOpeningKind;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.attempts.AttemptParameterFixtures;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.attempts.model.OpeningOverrides;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.model.PublicationJournal;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAccess;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeArchivedOutbox;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePublishedOutbox;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeDraftTransactions;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCreationIdempotencyService;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePublicationTransactions;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationRevisionGate;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengePublicationRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

/**
 * A practical challenge published through a confirmed freeze opens attempts even though the
 * separate content event never arrived: the receipt is registered with the publication itself.
 */
@SuppressWarnings("PMD.CommentSize")
class PublicationWithoutContentEventTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-14T10:00:00Z"), ZoneOffset.UTC);
    private static final UUID ID = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");

    private final Map<UUID, PracticalContentReceiptEntity> stored = new HashMap<>();
    private ChallengeRepository challenges;
    private AttemptRepository attempts;
    private PublicationRevisionGate gate;
    private ChallengeLifecycle lifecycle;
    private AttemptOpeningTransactions openings;
    private ChallengeEntity challenge;
    private CurrentUser editor;
    private ChallengePublicationRevisionEntity pinned;

    @BeforeEach
    void setUp() {
        challenges = mock(ChallengeRepository.class);
        attempts = mock(AttemptRepository.class);
        AcademicVersions versions = mock(AcademicVersions.class);
        ChallengeAccess access = mock(ChallengeAccess.class);
        gate = mock(PublicationRevisionGate.class);
        // Real confirmation service over an in-memory receipt store; no content event is ever recorded.
        GatewayPracticalChallengeClient practical = mock(GatewayPracticalChallengeClient.class);
        ContentConfirmation content = new ContentConfirmation(access, receipts(), mock(ChallengeEditing.class),
                mock(GatewayTheoreticalChallengeClient.class), practical);
        ChallengePublicationTransactions transactions = new ChallengePublicationTransactions(challenges, versions,
                content, access, mock(ChallengeArchivedOutbox.class), mock(ChallengePublishedOutbox.class),
                mock(GatewayTheoreticalChallengeClient.class), gate, CLOCK);
        lifecycle = new ChallengeLifecycle(challenges, versions, mock(DefinitionValidation.class), practical, CLOCK,
                mock(ChallengeDraftTransactions.class), mock(ChallengeCreationIdempotencyService.class),
                mock(CourseAccessClient.class), transactions);
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        openings = new AttemptOpeningTransactions(challenges, versions, attempts, content,
                mock(AttemptExpirationScheduler.class), mock(AttemptOpeningRules.class), manager);
        openings.setPublicationRevisionGate(gate);
        openings.setPenaltySources(mock(XpPenaltySourceRecorder.class));
        openings.setExceptionalClosure(mock(AttemptExceptionalClosure.class));
        openings.setStatusEvents(mock(AttemptClosureOutbox.class));

        editor = new CurrentUser(UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);
        challenge = ChallengeEntity.builder().id(ID).authorId(editor.id()).type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.DRAFT).currentVersion(1).createdAt(LocalDateTime.now()).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(ID)
                .versionNumber(1).title("T").description("D").difficulty(ChallengeDifficulty.BASIC).retries(1)
                .approvalThreshold(50).contentReference("ref").llmAllowed(false).build();
        when(versions.current(challenge)).thenReturn(version);
        when(access.findForUpdateIfPresent(ID)).thenReturn(Optional.of(challenge));
        when(challenges.findById(ID)).thenReturn(Optional.of(challenge));
        when(access.writableForUpdate(ID, editor)).thenReturn(challenge);
        when(access.findForUpdate(ID)).thenReturn(challenge);
        when(gate.enabled()).thenReturn(true);
        when(gate.isPublicationUsable(any())).thenReturn(true);
        pinned = ChallengePublicationRevisionEntity.builder().id(UUID.randomUUID()).challengeId(ID)
                .publicationId("pub-1").practicalRevision("rev-1").build();
        when(gate.usableFreeze(any())).thenReturn(Optional.of(pinned));
        when(attempts.saveAndFlush(any(AttemptEntity.class))).thenAnswer(call -> call.getArgument(0));
        when(attempts.countBudgetAttempts(any(), any(), any(), any(), any())).thenReturn(0L);
    }

    private PracticalContentReceiptRepository receipts() {
        PracticalContentReceiptRepository repository = mock(PracticalContentReceiptRepository.class);
        when(repository.existsById(any())).thenAnswer(call -> stored.containsKey(call.<UUID>getArgument(0)));
        when(repository.saveAndFlush(any())).thenAnswer(call -> {
            PracticalContentReceiptEntity receipt = call.getArgument(0);
            stored.put(receipt.getChallengeId(), receipt);
            return receipt;
        });
        return repository;
    }

    private AttemptEntity open() {
        return provision(UUID.randomUUID(), ID, UUID.randomUUID(), UUID.randomUUID(),
                ChallengeCategory.NORMAL,
                new RewardSnapshotCapture.CapturedParameters(AttemptParameterFixtures.rewardSnapshot(), 3),
                new OpeningOverrides(false, NodeCustomParameters.NONE));
    }

    @Test
    @DisplayName("publishing through a confirmed freeze lets an attempt open without the content event")
    void confirmedFreezeOpensAttemptsWithoutTheContentEvent() {
        when(gate.requireFrozen(any(), any())).thenReturn(Optional.of(new PublicationJournal(pinned.getId(), ID,
                UUID.randomUUID(), PublicationRevisionStatus.CONFIRMED, "digest", "pub-1", "rev-1", null)));
        assertThat(stored).isEmpty();

        assertThat(lifecycle.status(ID, "PUBLISHED", null, editor).status()).isEqualTo("PUBLISHED");
        AttemptEntity attempt = open();

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(attempt.getPublicationId()).isEqualTo("pub-1");
        assertThat(attempt.getPublicationRevision()).isEqualTo("rev-1");
        assertThat(stored).containsOnlyKeys(ID);
    }

    @Test
    @DisplayName("without a freeze receipt an opening on a published practical challenge stays fail-closed")
    void openingStaysClosedWithoutAnyContentEvidence() {
        challenge.setStatus(ChallengeStatus.PUBLISHED);

        assertThatThrownBy(this::open)
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        refusal -> assertThat(refusal.getCode()).isEqualTo("PRACTICAL_CONTENT_NOT_READY"));
    }

    private AttemptEntity provision(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            ChallengeCategory category, RewardSnapshotCapture.CapturedParameters captured) {
        return provision(studentId, challengeId, courseId, nodeId, category, captured, OpeningOverrides.NONE);
    }

    private AttemptEntity provision(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            ChallengeCategory category, RewardSnapshotCapture.CapturedParameters captured, OpeningOverrides overrides) {
        return openings.saveProvisioning(new AttemptTarget(studentId, challengeId, courseId, nodeId),
                new AttemptOpeningKind(category, false), captured, overrides, false);
    }
}
