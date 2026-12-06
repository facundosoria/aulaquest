package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The dispatcher runs outside any transaction (see
 * {@code EvaluationService#dispatchAndRecordRunId}), so the attempt it loads
 * is detached as soon as the repository call returns. This test reproduces
 * that against the real schema: the challenge association is lazy, and reading
 * the course id from a proxy of a closed session used to throw
 * {@code LazyInitializationException}, leaving the correction partial forever.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class HttpSandboxDispatcherDetachedAttemptTest {

    private static final String COURSE_ID = "course-42";

    private static final String DELIVERED_SHA = "1111111111111111111111111111111111111111";

    private static final String PINNED_TESTS_SHA = "2222222222222222222222222222222222222222";

    @Autowired
    private LanguageJpaRepository languageRepository;

    @Autowired
    private ProfileJpaRepository profileRepository;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypeRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private String attemptId;

    // The test commits its rows (no ambient transaction), so it removes them itself,
    // children first, to leave the shared cached context untouched. The JAVA language
    // row is shared reference data that AttemptFixture finds or creates, and other test
    // classes in this cached context commit profiles against it, so it is never removed.
    @AfterEach
    void removeCommittedRows() {
        if (attemptId == null) {
            return;
        }
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            AttemptEntity attempt = attemptRepository.findById(attemptId).orElseThrow();
            PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
            ChallengeTypeEntity challengeType = challenge.getChallengeType();
            ProfileEntity profile = challengeType.getProfile();
            attemptRepository.delete(attempt);
            challengeRepository.delete(challenge);
            challengeTypeRepository.delete(challengeType);
            profileRepository.delete(profile);
        });
    }

    private static SandboxDispatchPins passThroughPins() {
        SandboxDispatchPins pins = mock(SandboxDispatchPins.class);
        when(pins.pinned(any())).thenAnswer(call -> call.getArgument(0));
        return pins;
    }

    // NOT_SUPPORTED suspends @DataJpaTest's ambient transaction, so the dispatcher
    // loads the attempt with no surrounding session, exactly like production.
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void dispatchesAnAttemptWhoseChallengeIsLoadedOutsideAnyTransaction() {
        AttemptEntity saved = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("student-1");
        attemptId = saved.getId();
        jdbcTemplate.update("update practical_challenges set course_id = ?, tests_version_commit_sha = ? "
                + "where practical_challenge_id = ?", COURSE_ID, PINNED_TESTS_SHA, saved.getPracticalChallenge().getId());
        jdbcTemplate.update("update attempts set submitted_sha = ? where attempt_id = ?", DELIVERED_SHA, saved.getId());
        SandboxExecutionClient client = mock(SandboxExecutionClient.class);
        when(client.submitExecution(any(SandboxExecutionRequest.class)))
                .thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());
        HttpSandboxDispatcher dispatcher = new HttpSandboxDispatcher(attemptRepository, client,
                new SandboxClientProperties(), new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry(
                        List.of(new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule())),
                passThroughPins(), attempt -> java.util.Optional.empty());

        DispatchOutcome outcome = dispatcher.dispatch(saved.getId(),
                List.of(SourceFile.builder().path("Solution.java").content("class Solution {}").build()),
                List.of(), EvaluationProfiles.advanced());

        assertTrue(outcome.isPending());
        assertEquals("exec-1", outcome.getSandboxExecutionId());
        ArgumentCaptor<SandboxExecutionRequest> captor = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(captor.capture());
        assertEquals(saved.getCourseCohortId(), captor.getValue().getCourseId());
        assertEquals("student-1", captor.getValue().getStudentId());
        assertEquals(DELIVERED_SHA, captor.getValue().getSourceSha());
        assertEquals(PINNED_TESTS_SHA, captor.getValue().getTestsSha());
    }
}
