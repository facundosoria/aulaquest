package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Only the stacks of components the evaluation declares reach the Sandbox, which refuses any other one with
 * STACK_DISPATCH_MISMATCH. The declaration is the one frozen by the publication when the run uses the commit it was
 * read from, otherwise the one read at the commit the run is really sent with.
 */
class DeclaredComponentStacksTest {

    private static final String FROZEN_TESTS = "a".repeat(40);

    private static final String OTHER_TESTS = "b".repeat(40);

    private static final String CHALLENGE = "challenge-1";

    private static final ComponentStack API = new ComponentStack("api", "aspnet-core-efcore-sqlite");

    private static final ComponentStack WEB = new ComponentStack("web", "javascript-frontend");

    private final RecordingReader reader = new RecordingReader();

    private final ComponentStackDispatch dispatch = enabled(reader);

    @Test
    void everyGradedComponentOfAMultiComponentCompositionKeepsItsStack() {
        PublishedComposition frozen = frozen(List.of("api", "web"), apiAndWeb());

        assertThat(dispatch.stacksOf(Optional.of(frozen), CHALLENGE, FROZEN_TESTS)).containsExactly(API, WEB);
        assertThat(reader.calls).isZero();
    }

    @Test
    void aSupportComponentTheEvaluationDoesNotDeclareIsNotSentAndNothingIsReadFromGit() {
        PublishedComposition frozen = frozen(List.of("api"), apiAndWeb());

        assertThat(dispatch.stacksOf(Optional.of(frozen), CHALLENGE, FROZEN_TESTS)).containsExactly(API);
        assertThat(reader.calls).isZero();
    }

    @Test
    void aComponentWithoutAStackIsNeverInventedEvenWhenItIsDeclared() {
        PublishedComposition frozen = frozen(List.of("api", "tool"),
                component("api", API.stackId()), component("tool", null));

        assertThat(dispatch.stacksOf(Optional.of(frozen), CHALLENGE, FROZEN_TESTS)).containsExactly(API);
    }

    @Test
    void anotherTestsCommitIsFilteredByTheEvaluationAtThatCommit() {
        reader.declare(OTHER_TESTS, List.of("api"));
        PublishedComposition frozen = frozen(List.of("api", "web"), apiAndWeb());

        assertThat(dispatch.stacksOf(Optional.of(frozen), CHALLENGE, OTHER_TESTS)).containsExactly(API);
        assertThat(reader.asked).containsExactly(CHALLENGE + "@" + OTHER_TESTS);
    }

    @Test
    void anotherTestsCommitThatDeclaresMoreKeepsTheStacksItDeclares() {
        reader.declare(OTHER_TESTS, List.of("api", "web"));
        PublishedComposition frozen = frozen(List.of("api"), apiAndWeb());

        assertThat(dispatch.stacksOf(Optional.of(frozen), CHALLENGE, OTHER_TESTS)).containsExactly(API, WEB);
    }

    @Test
    void aPublicationThatDidNotFreezeTheDeclaredComponentsReadsThemAtTheCommitBeingSent() {
        reader.declare(FROZEN_TESTS, List.of("api"));
        PublishedComposition legacy = frozen(null, apiAndWeb());

        assertThat(dispatch.stacksOf(Optional.of(legacy), CHALLENGE, FROZEN_TESTS)).containsExactly(API);
    }

    @Test
    void aPublicationThatFrozeNoTestsCommitReadsTheEvaluationAtTheCommitBeingSent() {
        reader.declare(OTHER_TESTS, List.of("api"));
        PublishedComposition frozen = new PublishedComposition(uuid(), "r".repeat(64), document(apiAndWeb()), Map.of(),
                null, List.of("api", "web"));

        assertThat(dispatch.stacksOf(Optional.of(frozen), CHALLENGE, OTHER_TESTS)).containsExactly(API);
    }

    @Test
    void anEvaluationThatCannotBeReadAtTheCommitFallsBackToEveryStack() {
        PublishedComposition frozen = frozen(List.of("api"), apiAndWeb());

        assertThat(dispatch.stacksOf(Optional.of(frozen), CHALLENGE, OTHER_TESTS)).containsExactly(API, WEB);
        assertThat(reader.calls).isEqualTo(1);
    }

    @Test
    void aRepositoryThatCannotBeReadFallsBackToEveryStackInsteadOfFailingTheDispatch() {
        reader.failWith(new IllegalStateException("provider down"));
        PublishedComposition frozen = frozen(List.of("api"), apiAndWeb());

        assertThat(dispatch.stacksOf(Optional.of(frozen), CHALLENGE, OTHER_TESTS)).containsExactly(API, WEB);
    }

    @Test
    void anUnknownChallengeOrCommitSendsEveryStackWithoutReading() {
        PublishedComposition frozen = frozen(List.of("api"), apiAndWeb());

        assertThat(dispatch.stacksOf(Optional.of(frozen), null, OTHER_TESTS)).containsExactly(API, WEB);
        assertThat(dispatch.stacksOf(Optional.of(frozen), CHALLENGE, null)).containsExactly(API, WEB);
        assertThat(dispatch.stacksOf(Optional.of(frozen), CHALLENGE, " ")).containsExactly(API, WEB);
        assertThat(reader.calls).isZero();
    }

    @Test
    void aSingleComponentCompositionAndAnUnpinnedAttemptAreUnchanged() {
        PublishedComposition single = frozen(List.of("api"), component("api", API.stackId()));

        assertThat(dispatch.stacksOf(Optional.of(single), CHALLENGE, FROZEN_TESTS)).containsExactly(API);
        assertThat(dispatch.stacksOf(Optional.empty(), CHALLENGE, FROZEN_TESTS)).isEmpty();
    }

    @Test
    void aDisabledDeploymentSendsNothingWhateverWasDeclaredAndReadsNothing() {
        PublishedComposition frozen = frozen(List.of("api", "web"), apiAndWeb());

        assertThat(ComponentStackDispatch.disabled().stacksOf(Optional.of(frozen), CHALLENGE, OTHER_TESTS))
                .isEmpty();
        assertThat(reader.calls).isZero();
    }

    @Test
    void aRunWithoutPublicationIsFilteredByTheEvaluationAtItsTestsCommit() {
        reader.declare(OTHER_TESTS, List.of("api"));

        assertThat(dispatch.stacksOf(document(apiAndWeb()), CHALLENGE, OTHER_TESTS)).containsExactly(API);
        assertThat(dispatch.stacksOf(document(apiAndWeb()), CHALLENGE, FROZEN_TESTS)).containsExactly(API, WEB);
        assertThat(dispatch.stacksOf((CompositionDocument) null, CHALLENGE, OTHER_TESTS)).isEmpty();
    }

    @Test
    void theStackPlanOfARunWithoutPublicationCarriesOnlyTheDeclaredStacks() {
        reader.declare(OTHER_TESTS, List.of("api"));

        Optional<ComponentStackDispatch.StackPlan> plan = dispatch.planOf(API.stackId(), document(apiAndWeb()),
                CHALLENGE, OTHER_TESTS);

        assertThat(plan).hasValueSatisfying(found -> {
            assertThat(found.stacks()).containsExactly(API);
            assertThat(found.profileId()).isEqualTo("dotnet10-mstest");
        });
    }

    @Test
    void theStackPlanKeepsEveryStackWhenTheEvaluationCannotBeRead() {
        Optional<ComponentStackDispatch.StackPlan> plan = dispatch.planOf(API.stackId(), document(apiAndWeb()),
                CHALLENGE, OTHER_TESTS);

        assertThat(plan).hasValueSatisfying(found -> assertThat(found.stacks()).containsExactly(API, WEB));
    }

    @Test
    void theStackPlanOfADraftIsFilteredByTheEvaluationAmongItsFiles() {
        List<WorkspaceFile> draft = List.of(new WorkspaceFile("tests/composition-evaluation.json",
                "{\"composition_version\":2,\"selected_components\":[\"api\"],"
                        + "\"components\":[{\"component_id\":\"api\",\"hidden_tests\":[]}]}"));

        assertThat(dispatch.planOf(API.stackId(), document(apiAndWeb()), draft))
                .hasValueSatisfying(found -> assertThat(found.stacks()).containsExactly(API));
        assertThat(dispatch.planOf(API.stackId(), document(apiAndWeb()), List.<WorkspaceFile>of()))
                .hasValueSatisfying(found -> assertThat(found.stacks()).containsExactly(API, WEB));
        assertThat(reader.calls).isZero();
    }

    @Test
    void aStackPlanNeedsAWebStackOfTheContract() {
        assertThat(dispatch.planOf("unknown-stack", document(apiAndWeb()), CHALLENGE, OTHER_TESTS)).isEmpty();
        assertThat(reader.calls).isZero();
    }

    @Test
    void aFirstGradeSendsOnlyTheDeclaredStacks() {
        SandboxExecutionClient client = dispatchedWith(frozen(List.of("api"), apiAndWeb()), null);

        assertThat(sent(client).getComponentStacks()).containsExactly(API);
    }

    @Test
    void aFirstGradePinnedToAnotherTestsCommitSendsTheStacksThatCommitDeclares() {
        reader.declare("c".repeat(40), List.of("api"));

        SandboxExecutionClient client = dispatchedWith(frozen(List.of("api", "web"), apiAndWeb()), "c".repeat(40));

        assertThat(sent(client).getComponentStacks()).containsExactly(API);
    }

    @Test
    void aFirstGradeOfAPublicationWithoutDeclaredComponentsReadsThemFromTheCommit() {
        reader.declare(FROZEN_TESTS, List.of("api"));

        SandboxExecutionClient client = dispatchedWith(frozen(null, apiAndWeb()), null);

        assertThat(sent(client).getComponentStacks()).containsExactly(API);
    }

    @Test
    void aFirstGradeWhoseEvaluationCannotBeReadSendsEveryStack() {
        SandboxExecutionClient client = dispatchedWith(frozen(null, apiAndWeb()), null);

        assertThat(sent(client).getComponentStacks()).containsExactly(API, WEB);
    }

    @Test
    void aPinnedDispatchThatHoldsAnotherTestsCommitDecidesTheStacksAgainForThatCommit() {
        reader.declare("d".repeat(40), List.of("api", "web"));
        SandboxDispatchPins pins = mock(SandboxDispatchPins.class);
        PublishedComposition frozen = frozen(List.of("api"), apiAndWeb());
        when(pins.pinned(any())).thenAnswer(call -> {
            SandboxExecutionRequest current = call.getArgument(0);
            return SandboxExecutionRequest.builder().attemptId(current.getAttemptId())
                    .profileId(current.getProfileId()).studentId(current.getStudentId())
                    .courseId(current.getCourseId()).sourceRepo(current.getSourceRepo())
                    .sourceSha(current.getSourceSha()).testsRepo(current.getTestsRepo())
                    .testsSha("d".repeat(40)).testsPath(current.getTestsPath())
                    .idempotencyKey(current.getIdempotencyKey()).publicationId(current.getPublicationId())
                    .publicationRevision(current.getPublicationRevision()).build();
        });

        SandboxExecutionClient client = dispatchedWith(frozen, null, pins);

        assertThat(sent(client).getComponentStacks()).containsExactly(API, WEB);
    }

    private SandboxExecutionClient dispatchedWith(PublishedComposition frozen, String explicitTestsSha) {
        SandboxDispatchPins pins = mock(SandboxDispatchPins.class);
        when(pins.pinned(any())).thenAnswer(call -> call.getArgument(0));
        return dispatchedWith(frozen, explicitTestsSha, pins);
    }

    private SandboxExecutionClient dispatchedWith(PublishedComposition frozen, String explicitTestsSha,
            SandboxDispatchPins pins) {
        AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(CHALLENGE)
                .courseId("course-1").repositoryUrl("https://github.com/owner/template")
                .versionCommitSha("main-head-sha").testsVersionCommitSha("draft-tests-sha").build();
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").studentId("student-1")
                .practicalChallenge(challenge).courseCohortId("cohort-1")
                .repositoryUrl("https://github.com/owner/attempt").build();
        attempt.recordSubmission("delivered-sha");
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));
        SandboxExecutionClient client = mock(SandboxExecutionClient.class);
        when(client.submitExecution(any(SandboxExecutionRequest.class)))
                .thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());
        PublishedCompositionPort published = ignored -> Optional.of(frozen);
        new HttpSandboxDispatcher(attempts, client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), pins, published, dispatch)
                .dispatch("attempt-1", List.of(), List.of(), EvaluationProfiles.advanced(), explicitTestsSha);
        return client;
    }

    private static SandboxExecutionRequest sent(SandboxExecutionClient client) {
        ArgumentCaptor<SandboxExecutionRequest> captor = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(captor.capture());
        return captor.getValue();
    }

    private static ComponentStackDispatch enabled(DeclaredComponentsReader declared) {
        WebStackProperties properties = new WebStackProperties();
        properties.setDispatchComponentStacks(true);
        return new ComponentStackDispatch(properties, id -> API.stackId().equals(id)
                ? Optional.of(new WebStackContract.Stack(id, "csharp", "aspnet_core", "efcore_sqlite", "HTTP_SERVICE",
                        ".", 8080, null, null, null, null, "dotnet10-mstest", "PLANNED"))
                : Optional.empty(), declared);
    }

    private static Component[] apiAndWeb() {
        return new Component[] {component("api", API.stackId()), component("web", WEB.stackId())};
    }

    static PublishedComposition frozen(List<String> declared, Component... components) {
        return new PublishedComposition(uuid(), "r".repeat(64), document(components), Map.of(), FROZEN_TESTS,
                declared);
    }

    private static CompositionDocument document(Component... components) {
        return new CompositionDocument(CompositionDocument.VERSION, 1, List.of(components));
    }

    private static UUID uuid() {
        return UUID.fromString("0b7f5a52-8f0e-3c1d-9a44-5d2d6f0e1c11");
    }

    private static Component component(String id, String stackId) {
        return new Component(id, "java", "java-21", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, ".",
                List.of(), List.of(), List.of(), stackId, null);
    }

    /** Answers from a table, and remembers what it was asked. */
    private static final class RecordingReader implements DeclaredComponentsReader {

        private final Map<String, List<String>> declared = new HashMap<>();

        private final List<String> asked = new ArrayList<>();

        private int calls;

        private RuntimeException failure;

        void declare(String testsSha, List<String> ids) {
            declared.put(testsSha, ids);
        }

        void failWith(RuntimeException error) {
            failure = error;
        }

        @Override
        public Optional<List<String>> declaredAt(String challengeId, String testsSha) {
            calls++;
            asked.add(challengeId + "@" + testsSha);
            if (failure != null) {
                throw failure;
            }
            return Optional.ofNullable(declared.get(testsSha));
        }
    }
}
