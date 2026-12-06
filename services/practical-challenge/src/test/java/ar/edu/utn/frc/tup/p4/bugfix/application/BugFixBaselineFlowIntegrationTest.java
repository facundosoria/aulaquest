package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineRepository;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateCommittedEvent;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;

/**
 * The whole chain against a real database, with real commits: a template save
 * that commits requests a run in a transaction of its own, the run starts once
 * that request commits, and its answer is recorded on the run.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({BugFixBaselineService.class, BugFixBaselineListeners.class, BugFixBaselineFlowIntegrationTest.Runner.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class, BugFixBaselineFlowIntegrationTest.AccessConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BugFixBaselineFlowIntegrationTest {

    @TestConfiguration
    static class Runner {

        @Bean
        RecordingRunner recordingRunner() {
            return new RecordingRunner();
        }

        /** The template reader, which gives the composition of a web challenge; it reads nothing here. */
        @Bean
        WorkspaceService workspaceService() {
            return mock(WorkspaceService.class);
        }
    }

    /** Records each run it is asked for and answers what the test set. */
    static final class RecordingRunner implements BugFixBaselineRunner {

        private final List<BaselineRun> runs = new CopyOnWriteArrayList<>();

        private volatile BaselineHandoff next;

        @Override
        public BaselineHandoff start(BaselineRun run) {
            runs.add(run);
            return next;
        }
    }

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private RecordingRunner runner;

    @Autowired
    private BugFixBaselineService service;

    @Autowired
    private BugFixBaselineRepository baselines;

    @Autowired
    private LanguageJpaRepository languages;

    @Autowired
    private ProfileJpaRepository profiles;

    @Autowired
    private ChallengeTypeJpaRepository types;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Test
    void aSavedTemplateEndsWithAReadyRunThatLetsAttemptsStart() {
        PracticalChallengeEntity challenge = bugFixingChallenge();
        runner.next = BaselineHandoff.ended(BaselineOutcome.of(RunnerResult.of(null, List.of(
                CaseResult.builder().caseId("CalcTest#divides").passed(false).build(),
                CaseResult.builder().caseId("CalcTest#adds").passed(true).build()))));

        saveTemplate(challenge.getId());

        BugFixBaselineEntity run = baselines.findFirstByChallengeIdOrderByRequestedAtDesc(challenge.getId())
                .orElseThrow();
        assertThat(run.getStatus()).isEqualTo(BaselineStatus.READY);
        assertThat(run.failingTestIds()).containsExactly("CalcTest#divides");
        assertThat(run.passingTestIds()).containsExactly("CalcTest#adds");
        assertThat(runner.runs).filteredOn(r -> r.getChallengeId().equals(challenge.getId())).singleElement()
                .satisfies(r -> {
                    assertThat(r.getTemplateCommitSha()).isEqualTo(challenge.getVersionCommitSha());
                    assertThat(r.getTestsCommitSha()).isEqualTo(challenge.getTestsVersionCommitSha());
                    assertThat(r.getLanguage()).isEqualTo(ProgrammingLanguage.JAVA);
                });
        PracticalChallengeEntity stored = challenges.findByIdWithType(challenge.getId()).orElseThrow();
        assertThatCode(() -> service.requireReady(stored)).doesNotThrowAnyException();
    }

    @Test
    void aRunInFlightIsCompletedByTheSandboxAnswer() {
        PracticalChallengeEntity challenge = bugFixingChallenge();
        String executionId = UUID.randomUUID().toString();
        runner.next = BaselineHandoff.inFlight(executionId);

        saveTemplate(challenge.getId());

        assertThat(service.isAwaiting(executionId)).isTrue();
        service.recordSandboxAnswer(executionId, SandboxResult.builder().sandboxExecutionId(executionId)
                .runnerResult(RunnerResult.of(null, List.of(
                        CaseResult.builder().caseId("CalcTest#adds").passed(true).build()))).build());

        assertThat(service.isAwaiting(executionId)).isFalse();
        BugFixBaselineEntity run = baselines.findBySandboxExecutionId(executionId).orElseThrow();
        assertThat(run.getStatus()).isEqualTo(BaselineStatus.INVALID);
    }

    @Test
    void savingTheSameCommitsAgainRunsNothingNew() {
        PracticalChallengeEntity challenge = bugFixingChallenge();
        runner.next = BaselineHandoff.ended(BaselineOutcome.of(RunnerResult.of(null, List.of(
                CaseResult.builder().caseId("CalcTest#divides").passed(false).build()))));

        saveTemplate(challenge.getId());
        saveTemplate(challenge.getId());

        assertThat(runner.runs).filteredOn(r -> r.getChallengeId().equals(challenge.getId())).hasSize(1);
    }

    private void saveTemplate(String challengeId) {
        new TransactionTemplate(transactionManager).executeWithoutResult(
                status -> events.publishEvent(new TemplateCommittedEvent(challengeId)));
    }

    private PracticalChallengeEntity bugFixingChallenge() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        LanguageEntity language = languages.findById("java").orElseGet(() -> languages.save(
                LanguageEntity.builder().id("java").name(ProgrammingLanguage.JAVA.name()).build()));
        ProfileEntity profile = profiles.save(ProfileEntity.builder().id("profile-" + suffix)
                .name("java-input-output").language(language).version(1).active(true).build());
        ChallengeTypeEntity type = types.findById("java-bug-fixing-v1").orElseGet(() -> types.save(
                ChallengeTypeEntity.builder().id("java-bug-fixing-v1").profile(profile)
                        .modificationDatetime(Instant.now()).version(1).active(true).allowMultifile(true).build()));
        return challenges.save(PracticalChallengeEntity.builder()
                .id(UUID.randomUUID().toString())
                .challengeId("challenge-" + suffix)
                .challengeType(type)
                .statement("Fix the bug.")
                .repositoryUrl("https://github.com/org/challenge-" + suffix)
                .versionCommitSha(UUID.randomUUID().toString().replace("-", "").substring(0, 32) + "aaaaaaaa")
                .testsVersionCommitSha("b".repeat(40))
                .userCreatorId("professor-1")
                .courseId("course-1")
                .creationDatetime(Instant.now())
                .version(1)
                .build());
    }


    /**
     * Provides the course source port; the scenario has no cohort, so the creator rule decides.
     */
    @TestConfiguration
    static class AccessConfig {

        @Bean
        TeachingMembershipPort teachingMembershipPort() {
            return mock(TeachingMembershipPort.class);
        }
    }

}
