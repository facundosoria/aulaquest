package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.SandboxDispatchPinJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The Sandbox answers a known {@code Idempotency-Key} with the same run only when the content is the same,
 * and with {@code 409 SANDBOX_IDEMPOTENCY_CONFLICT} when it differs. So a dispatch repeated after the first
 * one (the sweeper's retry, the deadline recovery) has to carry the commits and repositories of the first,
 * even when the attempt or the challenge hold other values by then. Real schema, real pins, only the
 * Sandbox client is faked.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class HttpSandboxDispatcherPinTest {

    private static final String FIRST_DELIVERED_SHA = "1111111111111111111111111111111111111111";

    private static final String FIRST_TESTS_SHA = "2222222222222222222222222222222222222222";

    private static final String MOVED_DELIVERED_SHA = "3333333333333333333333333333333333333333";

    private static final String MOVED_TESTS_SHA = "4444444444444444444444444444444444444444";

    private static final String FROZEN_TESTS_SHA = "5555555555555555555555555555555555555555";

    private static final UUID PUBLICATION = UUID.fromString("0b7f5a52-8f0e-3c1d-9a44-5d2d6f0e1c11");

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
    private SandboxDispatchPinJpaRepository pinRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private SandboxExecutionClient client;

    private HttpSandboxDispatcher dispatcher;

    private AttemptEntity attempt;

    @BeforeEach
    void createsTheAttemptAndTheDispatcher() {
        attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("student-1");
        update(FIRST_DELIVERED_SHA, FIRST_TESTS_SHA, "course-1");
        client = mock(SandboxExecutionClient.class);
        when(client.submitExecution(any(SandboxExecutionRequest.class)))
                .thenReturn(SandboxExecutionResult.builder().executionId("run-1").build());
        SandboxDispatchPins pins = new SandboxDispatchPins(pinRepository, new TransactionTemplate(transactionManager));
        dispatcher = new HttpSandboxDispatcher(attemptRepository, client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), pins, attempt -> java.util.Optional.empty());
    }

    @Test
    void theFirstDispatchPinsTheContentItSends() {
        dispatch();

        SandboxExecutionRequest sent = lastSent(1);
        assertEquals(FIRST_DELIVERED_SHA, sent.getSourceSha());
        assertEquals(FIRST_TESTS_SHA, sent.getTestsSha());
        var pin = pinRepository.findById(attempt.getId()).orElseThrow();
        assertEquals(FIRST_DELIVERED_SHA, pin.getSourceSha());
        assertEquals(FIRST_TESTS_SHA, pin.getTestsSha());
        assertEquals(sent.getTestsRepo(), pin.getTestsRepo());
        assertEquals(sent.getTestsPath(), pin.getTestsPath());
    }

    @Test
    void aRetryAfterTheTestsAndTheCodeMovedSendsTheOriginalShasWithTheSameKey() {
        dispatch();
        SandboxExecutionRequest first = lastSent(1);

        update(MOVED_DELIVERED_SHA, MOVED_TESTS_SHA, "course-2");
        dispatch();

        SandboxExecutionRequest retry = lastSent(2);
        assertEquals(FIRST_DELIVERED_SHA, retry.getSourceSha());
        assertEquals(FIRST_TESTS_SHA, retry.getTestsSha());
        assertEquals(attempt.getCourseCohortId(), retry.getCourseId());
        assertEquals(first, retry, "the whole content, and therefore its hash, is the same");
        assertEquals(attempt.getId(), retry.getIdempotencyKey());
    }

    @Test
    void withoutAPinTheDispatchSendsTheCurrentContentAndPinsIt() {
        update(MOVED_DELIVERED_SHA, MOVED_TESTS_SHA, "course-1");

        dispatch();

        assertEquals(MOVED_DELIVERED_SHA, lastSent(1).getSourceSha());
        assertEquals(MOVED_TESTS_SHA, pinRepository.findById(attempt.getId()).orElseThrow().getTestsSha());
    }

    @Test
    void aPinFromBeforeTheStacksIsRepeatedAsItWasWhenItsProfileContradictsThem() {
        dispatchWithStacks(false);
        SandboxExecutionRequest first = lastSent(1);
        assertEquals("java21-junit", first.getProfileId());

        dispatchWithStacks(true);

        SandboxExecutionRequest retry = lastSent(2);
        assertEquals(first, retry, "the pinned profile never travels with stacks that contradict it");
        assertNull(retry.getComponentStacks());
        assertEquals("java21-junit", retry.getProfileId());
        assertEquals(FROZEN_TESTS_SHA, retry.getTestsSha());
    }

    @Test
    void aWebChallengeWhosePinContradictsItsStacksIsRefusedInsteadOfRunAsAConsole() {
        dispatchWithStacks(false);
        entityManager.flush();
        jdbcTemplate.update("update practical_challenges set stack_id = ? where practical_challenge_id = ?",
                SpringContractStacks.SPRING_STACK, attempt.getPracticalChallenge().getId());
        entityManager.clear();

        assertThrows(WebStackNotDispatchableException.class, () -> dispatchWithStacks(true));

        verify(client, times(1)).submitExecution(any(SandboxExecutionRequest.class));
    }

    @Test
    void aPinWithTheProfileOfItsStacksKeepsSendingThemOnARetry() {
        dispatchWithStacks(true);
        SandboxExecutionRequest first = lastSent(1);

        dispatchWithStacks(true);

        SandboxExecutionRequest retry = lastSent(2);
        assertEquals(first, retry);
        assertEquals("java21-spring", retry.getProfileId());
        assertEquals(List.of(new ComponentStack("api", SpringContractStacks.SPRING_STACK)),
                retry.getComponentStacks());
        assertEquals(FROZEN_TESTS_SHA, retry.getTestsSha());
    }

    private void dispatchWithStacks(boolean dispatchComponentStacks) {
        CompositionDocument document = new CompositionDocument(CompositionDocument.VERSION, 1, List.of(
                new CompositionDocument.Component("api", "java", "java-21", ExecutionFunction.BACKEND,
                        ExecutionMode.HTTP_SERVICE, ".", List.of(), List.of(), List.of(),
                        SpringContractStacks.SPRING_STACK, null)));
        PublishedCompositionPort published = target -> Optional.of(new PublishedComposition(PUBLICATION,
                "b".repeat(64), document, Map.of(), FROZEN_TESTS_SHA));
        SandboxDispatchPins pins = new SandboxDispatchPins(pinRepository, new TransactionTemplate(transactionManager));
        new HttpSandboxDispatcher(attemptRepository, client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), pins, published,
                SpringContractStacks.dispatch(dispatchComponentStacks))
                .dispatch(attempt.getId(), List.of(), List.of(), EvaluationProfiles.advanced());
    }

    private void dispatch() {
        dispatcher.dispatch(attempt.getId(),
                List.of(SourceFile.builder().path("Solution.java").content("class Solution {}").build()),
                List.of(), EvaluationProfiles.advanced());
    }

    private SandboxExecutionRequest lastSent(int expectedCalls) {
        ArgumentCaptor<SandboxExecutionRequest> captor = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client, times(expectedCalls)).submitExecution(captor.capture());
        return captor.getValue();
    }

    private void update(String deliveredSha, String testsSha, String courseId) {
        entityManager.flush();
        jdbcTemplate.update("update attempts set submitted_sha = ? where attempt_id = ?", deliveredSha,
                attempt.getId());
        jdbcTemplate.update("update practical_challenges set course_id = ?, tests_version_commit_sha = ? "
                + "where practical_challenge_id = ?", courseId, testsSha, attempt.getPracticalChallenge().getId());
        entityManager.clear();
    }
}
