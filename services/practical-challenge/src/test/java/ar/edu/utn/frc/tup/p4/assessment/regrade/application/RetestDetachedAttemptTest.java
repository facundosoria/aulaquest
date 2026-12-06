package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.AttemptRegradeRepository;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.FirstGradeStarter;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestSandboxDispatcher;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineView;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionWriter;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceSolutionSnapshotProvider;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The retest runs on threads that hold no persistence session (the scheduler that dispatches the queue and the
 * Kafka consumer that applies the sandbox result), so the attempt each step reads has to arrive with the
 * challenge and its type already loaded. These tests read a real attempt from the database, outside any
 * transaction, and run the real {@link RegradeInputs} over it; the attempt is detached when the step uses it, as
 * it is on those threads.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RetestDetachedAttemptTest {

    private static final String BUG_FIXING = "-bug-fixing-v1";
    private static final String SHA = "c".repeat(40);
    private static final Instant NOW = Instant.parse("2026-11-02T12:00:00Z");

    @Autowired
    private ApplicationContext context;

    @Autowired
    private AttemptJpaRepository attempts;

    private final AttemptTemplateBindingService bindings = mock(AttemptTemplateBindingService.class);
    private final BugFixGrading bugFixGrading = mock(BugFixGrading.class);
    private final EvaluationRubricService rubrics = mock(EvaluationRubricService.class);
    private final WorkspaceSolutionSnapshotProvider snapshots = mock(WorkspaceSolutionSnapshotProvider.class);
    private final EvaluationProfile profile = mock(EvaluationProfile.class);
    private RegradeInputs inputs;

    @BeforeEach
    void realInputsOverMockedCollaborators() {
        inputs = new RegradeInputs(snapshots, mock(InstructorTestFilesProvider.class), rubrics,
                mock(EngineCorrectionJpaRepository.class), bindings, bugFixGrading);
        when(rubrics.pinnedProfileReadOnly(any())).thenReturn(Optional.of(profile));
        when(snapshots.findFiles(any())).thenReturn(Optional.of(
                List.of(SourceFile.builder().path("A.java").content("class A {}").build())));
        when(bindings.templateVersion(any())).thenReturn("t".repeat(40));
        when(bindings.bugFixBaselineId(any())).thenReturn(UUID.randomUUID());
        when(bindings.typeRuleVersion(any())).thenReturn(BugFixGrading.NO_REGRESSION_RULE_VERSION);
        when(bugFixGrading.pinBaseline(any(), any(), any())).thenReturn(UUID.randomUUID().toString());
        when(bugFixGrading.baselineForAttempt(any(), any(), any())).thenReturn(
                BugFixBaselineView.builder().testsCommitSha("o".repeat(40)).build());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", BUG_FIXING})
    void theRetestOfAnAttemptIsRequestedWithoutASession(String typeSuffix) {
        String attemptId = deliveredAttempt(typeSuffix);
        AttemptRegradeRepository regrades = mock(AttemptRegradeRepository.class);
        RegradeRunner runner = mock(RegradeRunner.class);
        when(runner.requiresLocalTestFiles()).thenReturn(false);
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("execution-1", null));
        when(regrades.find(any(), any())).thenReturn(Optional.of(stored(attemptId)));
        @SuppressWarnings("unchecked")
        ObjectProvider<RegradeRunner> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(runner);
        AttemptRegradeService service = new AttemptRegradeService(regrades, mock(AttemptCodeReviewRepository.class),
                attempts, inputs, provider, Clock.fixed(NOW, ZoneOffset.UTC), 30);

        assertThatCode(() -> service.requestRetest(attemptId, "professor-1")).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", BUG_FIXING})
    void theResultOfARetestIsAppliedWithoutASession(String typeSuffix) {
        String attemptId = deliveredAttempt(typeSuffix);
        RegradeCopies copies = new RegradeCopies(inputs, mock(AttemptCodeReviewRepository.class), attempts);
        AttemptRegrade regrade = stored(attemptId);

        assertThatCode(() -> {
            assertThat(copies.profileOf(regrade)).isSameAs(profile);
            assertThat(copies.bugFixReferencesOf(regrade) != null).isEqualTo(BUG_FIXING.equals(typeSuffix));
            assertThat(copies.refactoringReferencesOf(regrade)).isNull();
            assertThat(copies.attemptOf(regrade).getId()).isEqualTo(attemptId);
            PracticalChallengeEntity challenge = copies.challengeOf(regrade);
            assertThat(BugFixGrading.isBugFixing(challenge)).isEqualTo(BUG_FIXING.equals(typeSuffix));
        }).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", BUG_FIXING})
    void theFirstGradeOfAnAttemptIsStartedWithoutASession(String typeSuffix) {
        String attemptId = deliveredAttempt(typeSuffix);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        RetestSandboxDispatcher dispatcher = mock(RetestSandboxDispatcher.class);
        when(dispatcher.dispatch(any(), any(), any())).thenReturn("execution-1");
        EngineService engine = mock(EngineService.class);
        when(engine.evaluateStatic(any(), any())).thenReturn(EngineResult.builder().build());
        EngineCorrectionWriter writer = mock(EngineCorrectionWriter.class);
        EngineCorrectionEntity saved = mock(EngineCorrectionEntity.class);
        when(saved.getId()).thenReturn(UUID.randomUUID());
        when(writer.save(any(), any(), any())).thenReturn(saved);
        FirstGradeStarter starter = new FirstGradeStarter(attempts, inputs, engine, writer, dispatcher,
                new TransactionTemplate(transactionManager));

        if (BUG_FIXING.equals(typeSuffix)) {
            // A challenge that pins its own baselines is refused on purpose; reaching that refusal means the
            // challenge type was read.
            assertThatThrownBy(() -> starter.start(attemptId, UUID.randomUUID()))
                    .isInstanceOf(RegradeConflictException.class);
        } else {
            assertThat(starter.start(attemptId, UUID.randomUUID())).isEqualTo(saved.getId());
        }
    }

    private String deliveredAttempt(String typeSuffix) {
        AttemptEntity attempt = new AttemptFixture(context).createAttemptOfType("student-1", typeSuffix);
        attempt.recordSubmission(SHA);
        return attempts.save(attempt).getId();
    }

    private static AttemptRegrade stored(String attemptId) {
        return new AttemptRegrade(UUID.randomUUID(), attemptId, null, null, SHA, List.of(), null,
                RegradeStatus.PENDING, null, null, List.of(), null, "professor-1", NOW, null);
    }
}
