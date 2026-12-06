package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.WorkspaceSnapshot;
import ar.edu.utn.frc.tup.p4.authoring.application.port.out.CourseAuthoringPolicyPort;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringProperties;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringOperationRepository;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringProposalRepository;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Proves the remote policy gate of the start use case runs outside the durable
 * transaction and challenge lock, and that the locked creation revalidates the
 * owner, the persisted cohort and the idempotency before writing anything.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({AuthoringOperationService.class, AuthoringProperties.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class,
        AuthoringOperationGateTransactionTest.TeachingConfig.class,
        AuthoringOperationGateTransactionTest.ClockConfig.class,
        AuthoringOperationGateTransactionTest.PolicyConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AuthoringOperationGateTransactionTest {

    private static final String TEACHER = "teacher-gate";

    private static final String COHORT = "01890ef0-7f90-4000-8000-000000000001";

    private static final String OTHER_COHORT = "01890ef0-7f90-4000-8000-000000000002";

    private static final String BASE = "base-revision-gate";

    private static final String EMPTY_MANIFEST_SHA =
            "4f53cda18c2baa0c0354bb5f9a3ecbe5ed12ab4d8e11ba873c2f11161202b945";

    @Autowired
    private AuthoringOperationService service;

    @Autowired
    private AuthoringOperationRepository operations;

    @Autowired
    private AuthoringProposalRepository proposals;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private LanguageJpaRepository languages;

    @Autowired
    private ProfileJpaRepository profiles;

    @Autowired
    private ChallengeTypeJpaRepository types;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private RecordingPolicy policy;

    @MockitoBean
    private WorkspaceSnapshotService snapshots;

    @MockitoBean
    private AuthoringOperationDispatcher dispatcher;

    @MockitoBean
    private KafkaCorrelationContext correlation;

    @MockitoBean
    private OrganizationAccess organizationAccess;

    private String challengeId;

    @BeforeEach
    void createsTheChallenge() {
        policy.reset();
        when(organizationAccess.missingResource(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TeachingConfig.membershipRevoked = false;
        proposals.deleteAll();
        operations.deleteAll();
        challengeId = UUID.randomUUID().toString();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        LanguageEntity language = languages.saveAndFlush(LanguageEntity.builder()
                .id("language-" + suffix).name("JAVA-" + suffix).build());
        ProfileEntity profile = profiles.saveAndFlush(ProfileEntity.builder()
                .id("profile-" + suffix).name("profile-" + suffix).language(language).version(1).active(true)
                .build());
        ChallengeTypeEntity type = types.saveAndFlush(ChallengeTypeEntity.builder()
                .id("type-" + suffix).profile(profile)
                .modificationDatetime(Instant.parse("2026-10-22T12:00:00Z"))
                .version(1).active(true).allowMultifile(true).build());
        challenges.saveAndFlush(PracticalChallengeEntity.builder()
                .id(challengeId).challengeId(challengeId).challengeType(type).statement("statement")
                .repositoryUrl("org/repository").versionCommitSha(BASE).courseId("course")
                .courseCohortId(COHORT).userCreatorId(TEACHER)
                .creationDatetime(Instant.parse("2026-10-22T12:00:00Z")).version(1)
                .provisioningStatus(ProvisioningStatus.READY).build());
        when(snapshots.snapshotFor(any(PracticalChallengeEntity.class), eq(TEACHER)))
                .thenReturn(new WorkspaceSnapshot(BASE, "snapshot", "[]",
                        List.of(new SnapshotFile("a.txt", "old", "before"))));
        when(correlation.current()).thenReturn(new KafkaCorrelationContext.Correlation(
                "00-00000000000000000000000000000001-0000000000000001-01", "request-gate"));
    }

    @Test
    void theRemoteGateRunsOutsideAnyTransactionAndCreatesTheOperation() {
        AuthoringOperationView view = service.start(command("key-create", "instruction"));

        assertThat(policy.transactionActive).isFalse();
        assertThat(policy.cohorts).containsExactly(COHORT);
        assertThat(view.replay()).isFalse();
        AuthoringOperationEntity stored = operations.findById(view.operation().getId()).orElseThrow();
        assertThat(stored.getCourseCohortId()).isEqualTo(COHORT);
        assertThat(stored.getStatus()).isEqualTo(AuthoringOperationStatus.PENDING_DISPATCH);
        verify(dispatcher).submitAfterCommit(stored.getId());
    }

    @Test
    void aForeignOwnerNeverConsultsCursosNorPersists() {
        assertThatThrownBy(() -> service.start(new AuthoringStartCommand(challengeId, "other-teacher",
                "key-owner", "instruction", null, null)))
                .isInstanceOf(PracticalChallengeNotFoundException.class);

        assertThat(policy.calls).hasValue(0);
        assertThat(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey("other-teacher", challengeId,
                "key-owner")).isEmpty();
        verify(dispatcher, never()).submitAfterCommit(anyString());
    }

    @Test
    void aMembershipRevokedDuringTheGateIsRejectedBeforePersistingOrDispatching() {
        policy.onCall = () -> TeachingConfig.membershipRevoked = true;

        assertThatThrownBy(() -> service.start(command("key-owner-race", "instruction")))
                .isInstanceOf(PracticalChallengeNotFoundException.class);

        assertThat(policy.cohorts).containsExactly(COHORT);
        assertThat(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(TEACHER, challengeId,
                "key-owner-race")).isEmpty();
        assertThat(operationCount()).isZero();
        verify(dispatcher, never()).submitAfterCommit(anyString());
    }

    @Test
    void aReplayDoesNotConsultCursosAgain() {
        String operationId = service.start(command("key-replay", "instruction")).operation().getId();

        AuthoringOperationView replay = service.start(command("key-replay", "instruction"));

        assertThat(replay.replay()).isTrue();
        assertThat(replay.operation().getId()).isEqualTo(operationId);
        assertThat(policy.calls).hasValue(1);
        assertThat(operationCount()).isEqualTo(1);
        assertThat(proposals.findByOperationId(operationId)).isEmpty();
    }

    @Test
    void aDifferentPayloadWithTheSameKeyIsRejectedWithoutConsultingCursos() {
        service.start(command("key-reused", "first instruction"));

        assertThatThrownBy(() -> service.start(command("key-reused", "second instruction")))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_IDEMPOTENCY_REUSED);
                });
        assertThat(policy.calls).hasValue(1);
        assertThat(operationCount()).isEqualTo(1);
    }

    @Test
    void aDeniedPolicyPersistsNothingAndNeverDispatchesTheLlm() {
        policy.fail = true;

        assertThatThrownBy(() -> service.start(command("key-denied", "instruction")))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE);
                });
        assertThat(operationCount()).isZero();
        verify(dispatcher, never()).submitAfterCommit(anyString());
    }

    @Test
    void aPersistedCohortThatChangedDuringTheGateFailsClosed() {
        policy.onCall = () -> new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                jdbc.update("update practical_challenges set course_cohort_id = ? where practical_challenge_id = ?",
                        OTHER_COHORT, challengeId));

        assertThatThrownBy(() -> service.start(command("key-cohort", "instruction")))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE);
                });
        assertThat(policy.cohorts).containsExactly(COHORT);
        assertThat(operationCount()).isZero();
        verify(dispatcher, never()).submitAfterCommit(anyString());
    }

    @Test
    void anIdenticalOperationInsertedWhileTheGateRunsIsReplayedInsteadOfDuplicated() {
        policy.onCall = () -> operations.save(concurrentOperation("key-race-same", "instruction"));

        AuthoringOperationView view = service.start(command("key-race-same", "instruction"));

        assertThat(view.replay()).isTrue();
        assertThat(policy.cohorts).containsExactly(COHORT);
        assertThat(operationCount()).isEqualTo(1);
        assertThat(proposals.findByOperationId(view.operation().getId())).isEmpty();
        verify(dispatcher, never()).submitAfterCommit(anyString());
    }

    @Test
    void anOperationInsertedWhileTheGateRunsIsRevalidatedInsteadOfDuplicated() {
        policy.onCall = () -> operations.save(concurrentOperation("key-race", "another instruction"));

        assertThatThrownBy(() -> service.start(command("key-race", "instruction")))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_IDEMPOTENCY_REUSED);
                });
        assertThat(operationCount()).isEqualTo(1);
        verify(dispatcher, never()).submitAfterCommit(anyString());
    }

    @Test
    void aDraftStartPersistsTheDraftSnapshotAndNeverReadsTheTemplate() {
        clearInvocations(snapshots);
        WorkspaceSnapshot draft = new WorkspaceSnapshot(BASE, "draft-sha",
                "[{\"path\":\"draft.txt\",\"content\":\"new\",\"sha256\":\"hash\"}]",
                List.of(new SnapshotFile("draft.txt", "new", "hash")));
        when(snapshots.draftSnapshot(eq(BASE), anyList())).thenReturn(draft);

        AuthoringOperationView view = service.start(commandWithDraft("key-draft", "instruction",
                List.of(new AuthoringStartCommand.DraftFile("draft.txt", "new"))));

        AuthoringOperationEntity stored = operations.findById(view.operation().getId()).orElseThrow();
        assertThat(stored.getSnapshot()).isEqualTo(draft.manifestJson());
        assertThat(stored.getSnapshotSha256()).isEqualTo(draft.sha256());
        assertThat(stored.getBaseRevision()).isEqualTo(BASE);
        assertThat(stored.getStatus()).isEqualTo(AuthoringOperationStatus.PENDING_DISPATCH);
        verify(snapshots, never()).snapshotFor(any(PracticalChallengeEntity.class), eq(TEACHER));
        verify(dispatcher).submitAfterCommit(stored.getId());
    }

    @Test
    void theStartCommandFreezesTheDraftListAndKeepsNullEntries() {
        List<AuthoringStartCommand.DraftFile> files = new ArrayList<>();
        files.add(new AuthoringStartCommand.DraftFile("a.txt", "A"));
        files.add(null);

        AuthoringStartCommand command = commandWithDraft("key-frozen", "instruction", files);
        files.clear();

        assertThat(command.draftFiles()).containsExactly(
                new AuthoringStartCommand.DraftFile("a.txt", "A"), null);
        assertThatThrownBy(() -> command.draftFiles()
                .add(new AuthoringStartCommand.DraftFile("b.txt", "B")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nullDraftFilesUseTheTemplateSnapshot() {
        clearInvocations(snapshots);
        AuthoringOperationView view = service.start(command("key-legacy-null", "instruction"));

        AuthoringOperationEntity stored = operations.findById(view.operation().getId()).orElseThrow();
        assertThat(stored.getSnapshot()).isEqualTo("[]");
        verify(snapshots).snapshotFor(any(PracticalChallengeEntity.class), eq(TEACHER));
        verify(snapshots, never()).draftSnapshot(any(), anyList());
    }

    @Test
    void anExplicitEmptyDraftIsNotTheLegacySnapshot() {
        clearInvocations(snapshots);
        WorkspaceSnapshot empty = new WorkspaceSnapshot(BASE, EMPTY_MANIFEST_SHA, "[]", List.of());
        when(snapshots.draftSnapshot(eq(BASE), anyList())).thenReturn(empty);

        AuthoringOperationView view = service.start(commandWithDraft("key-empty-draft", "instruction",
                List.of()));

        AuthoringOperationEntity stored = operations.findById(view.operation().getId()).orElseThrow();
        assertThat(stored.getSnapshot()).isEqualTo("[]");
        assertThat(stored.getSnapshotSha256()).isEqualTo(EMPTY_MANIFEST_SHA);
        verify(snapshots).draftSnapshot(eq(BASE), anyList());
        verify(snapshots, never()).snapshotFor(any(PracticalChallengeEntity.class), eq(TEACHER));
    }

    @Test
    void aReorderedDraftReplaysTheSameOperation() {
        when(snapshots.draftSnapshot(eq(BASE), anyList())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<WorkspaceFile> files = (List<WorkspaceFile>) invocation.getArgument(1);
            return snapshotOf(files);
        });

        String operationId = service.start(commandWithDraft("key-order", "instruction", List.of(
                new AuthoringStartCommand.DraftFile("b.txt", "B"),
                new AuthoringStartCommand.DraftFile("a.txt", "A")))).operation().getId();

        AuthoringOperationView replay = service.start(commandWithDraft("key-order", "instruction", List.of(
                new AuthoringStartCommand.DraftFile("a.txt", "A"),
                new AuthoringStartCommand.DraftFile("b.txt", "B"))));

        assertThat(replay.replay()).isTrue();
        assertThat(replay.operation().getId()).isEqualTo(operationId);
        assertThat(operationCount()).isEqualTo(1);
        assertThat(policy.calls).hasValue(1);
    }

    @Test
    void aDifferentDraftWithTheSameKeyIsRejected() {
        when(snapshots.draftSnapshot(eq(BASE), anyList())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<WorkspaceFile> files = (List<WorkspaceFile>) invocation.getArgument(1);
            return snapshotOf(files);
        });
        service.start(commandWithDraft("key-different-draft", "instruction",
                List.of(new AuthoringStartCommand.DraftFile("a.txt", "A"))));

        assertThatThrownBy(() -> service.start(commandWithDraft("key-different-draft", "instruction",
                List.of(new AuthoringStartCommand.DraftFile("a.txt", "B")))))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_IDEMPOTENCY_REUSED);
                });
        assertThat(operationCount()).isEqualTo(1);
    }

    @Test
    void aLegacyPayloadShapedInstructionCannotCollideWithADraftPayload() {
        when(snapshots.draftSnapshot(eq(BASE), anyList())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<WorkspaceFile> files = (List<WorkspaceFile>) invocation.getArgument(1);
            return snapshotOf(files);
        });
        String delimiterShapedInstruction = "do it\ndraft_snapshot_sha256="
                + snapshotOf(List.of(new WorkspaceFile("a.txt", "A"))).sha256();
        service.start(new AuthoringStartCommand(challengeId, TEACHER, "key-cross-forward",
                delimiterShapedInstruction, null, null));

        assertThatThrownBy(() -> service.start(commandWithDraft("key-cross-forward", "do it",
                List.of(new AuthoringStartCommand.DraftFile("a.txt", "A")))))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_IDEMPOTENCY_REUSED);
                });
        assertThat(operationCount()).isEqualTo(1);
    }

    @Test
    void aDraftPayloadCannotCollideWithALegacyPayloadShapedInstruction() {
        when(snapshots.draftSnapshot(eq(BASE), anyList())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<WorkspaceFile> files = (List<WorkspaceFile>) invocation.getArgument(1);
            return snapshotOf(files);
        });
        service.start(commandWithDraft("key-cross-reverse", "do it",
                List.of(new AuthoringStartCommand.DraftFile("a.txt", "A"))));
        String delimiterShapedInstruction = "do it\ndraft_snapshot_sha256="
                + snapshotOf(List.of(new WorkspaceFile("a.txt", "A"))).sha256();

        assertThatThrownBy(() -> service.start(new AuthoringStartCommand(challengeId, TEACHER,
                "key-cross-reverse", delimiterShapedInstruction, null, null)))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_IDEMPOTENCY_REUSED);
                });
        assertThat(operationCount()).isEqualTo(1);
    }

    @Test
    void aDraftDeniedByThePolicyPersistsNothingAndNeverDispatches() {
        when(snapshots.draftSnapshot(eq(BASE), anyList()))
                .thenReturn(snapshotOf(List.of(new WorkspaceFile("a.txt", "A"))));
        policy.fail = true;

        assertThatThrownBy(() -> service.start(commandWithDraft("key-draft-denied", "instruction",
                List.of(new AuthoringStartCommand.DraftFile("a.txt", "A")))))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE);
                });
        assertThat(operationCount()).isZero();
        verify(snapshots, never()).snapshotFor(any(PracticalChallengeEntity.class), eq(TEACHER));
        verify(dispatcher, never()).submitAfterCommit(anyString());
    }

    @Test
    void aStaleDraftRevisionIsRejectedBeforePersistenceOrDispatch() {
        when(snapshots.draftSnapshot(eq(BASE), anyList()))
                .thenReturn(snapshotOf(List.of(new WorkspaceFile("a.txt", "A"))));
        AuthoringStartCommand stale = new AuthoringStartCommand(challengeId, TEACHER, "key-stale-draft",
                "instruction", "old-base", List.of(new AuthoringStartCommand.DraftFile("a.txt", "A")));

        assertThatThrownBy(() -> service.start(stale))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_STALE_PROPOSAL);
                });
        assertThat(operationCount()).isZero();
        verify(snapshots, never()).snapshotFor(any(PracticalChallengeEntity.class), eq(TEACHER));
        verify(dispatcher, never()).submitAfterCommit(anyString());
    }

    private long operationCount() {
        Long count = jdbc.queryForObject(
                "select count(*) from authoring_operations where challenge_id = ?", Long.class, challengeId);
        return count == null ? 0 : count;
    }

    private AuthoringStartCommand command(String key, String instruction) {
        return new AuthoringStartCommand(challengeId, TEACHER, key, instruction, null, null);
    }

    private AuthoringStartCommand commandWithDraft(String key, String instruction,
            List<AuthoringStartCommand.DraftFile> files) {
        return new AuthoringStartCommand(challengeId, TEACHER, key, instruction, null, files);
    }

    private static WorkspaceSnapshot snapshotOf(List<WorkspaceFile> files) {
        return new WorkspaceSnapshotService(mock(ChallengeProvisioningService.class),
                new AuthoringProperties()).of(BASE, files);
    }

    private AuthoringOperationEntity concurrentOperation(String key, String instruction) {
        Instant now = Instant.parse("2026-10-22T12:00:00Z");
        return AuthoringOperationEntity.builder()
                .id(UUID.randomUUID().toString())
                .challengeId(challengeId)
                .teacherId(TEACHER)
                .courseCohortId(COHORT)
                .idempotencyKey(key)
                .payloadSha256(payloadSha256(instruction))
                .baseRevision(BASE)
                .snapshotSha256("b".repeat(64))
                .instruction(instruction)
                .snapshot("[]")
                .status(AuthoringOperationStatus.PENDING_DISPATCH)
                .dispatchAttempts(0)
                .nextDispatchAt(now)
                .expiresAt(now.plusSeconds(600))
                .requestId("request-race")
                .traceparent("00-00000000000000000000000000000001-0000000000000001-01")
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private String payloadSha256(String instruction) {
        return AuthoringWireJson.sha256("challenge_id=" + challengeId
                + "\nbase_revision=\ninstruction=" + instruction);
    }

    /**
     * Policy double that records the transaction state seen by the remote call.
     */
    static final class RecordingPolicy implements CourseAuthoringPolicyPort {

        /** Number of invocations. */
        private final AtomicInteger calls = new AtomicInteger();

        /** Cohorts received by the gate. */
        private final List<String> cohorts = new CopyOnWriteArrayList<>();

        /** Transaction state observed inside the gate. */
        private boolean transactionActive;

        /** Whether the gate denies the operation. */
        private boolean fail;

        /** Side effect executed inside the gate. */
        private Runnable onCall = () -> {
        };

        @Override
        public void requireAuthoringEnabled(String courseCohortId) {
            calls.incrementAndGet();
            cohorts.add(courseCohortId);
            transactionActive = TransactionSynchronizationManager.isActualTransactionActive();
            onCall.run();
            if (fail) {
                throw new AuthoringException(HttpStatus.SERVICE_UNAVAILABLE,
                        PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE,
                        "The course authoring policy cannot be confirmed");
            }
        }

        private void reset() {
            calls.set(0);
            cohorts.clear();
            transactionActive = false;
            fail = false;
            onCall = () -> {
            };
        }
    }

    /**
     * Deterministic clock of the scenario.
     */
    @TestConfiguration
    static class ClockConfig {

        @Bean
        Clock authoringClock() {
            return Clock.fixed(Instant.parse("2026-10-22T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    /**
     * Registers the recording policy as the only production port.
     */
    @TestConfiguration
    static class PolicyConfig {

        @Bean
        RecordingPolicy recordingPolicy() {
            return new RecordingPolicy();
        }
    }


    /**
     * Confirms the teacher of the scenario as a professor of the cohort, through the course source port.
     */
    @TestConfiguration
    static class TeachingConfig {

        static volatile boolean membershipRevoked;

        @Bean
        TeachingMembershipPort teachingMembershipPort() {
            TeachingMembershipPort port = mock(TeachingMembershipPort.class);
            when(port.teachingMembershipOf(anyString(), eq(TEACHER)))
                    .thenAnswer(invocation -> membershipRevoked
                            ? Optional.empty()
                            : Optional.of(new TeachingMembership(COHORT, TEACHER, TeachingRole.PROFESSOR)));
            return port;
        }
    }

}
