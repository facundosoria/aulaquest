package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DeclaredComponentsReader;
import ar.edu.utn.frc.tup.p4.engine.dispatch.WebStackNotDispatchableException;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A retest sends the delivered code of an attempt to the sandbox under an identity of its own, against the tests
 * the challenge has now, so it never collides with the pinned first dispatch of the attempt.
 */
class RetestSandboxDispatcherTest {

    private static final String DELIVERED = "d".repeat(40);
    private static final String TESTS = "9".repeat(40);
    private static final UUID PUBLICATION = UUID.fromString("0b7f5a52-8f0e-3c1d-9a44-5d2d6f0e1c11");
    private static final String REVISION = "b".repeat(64);

    private final SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
    private final ToolchainRegistry toolchains = new ToolchainRegistry(List.of(new JavaToolchainModule()));
    private final RetestSandboxDispatcher dispatcher = new RetestSandboxDispatcher(sandbox,
            new SandboxClientProperties(), toolchains);
    private final EvaluationProfile profile = EvaluationProfile.builder().language(ProgrammingLanguage.JAVA).build();
    private PracticalChallengeEntity challenge;

    @BeforeEach
    void thePlatformAnswersWithARun() {
        challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .repositoryUrl("https://github.com/Acme/challenge-tests").testsVersionCommitSha(TESTS).build();
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());
    }

    @Test
    void theRunKeepsTheStudentCodeAndTheDeliveredCommitButHasItsOwnIdentityAndTheCurrentTests() {
        AttemptEntity attempt = attempt("https://github.com/Acme/student-repo", "cohort-1", DELIVERED);

        assertThat(dispatcher.dispatch(attempt, "item-1", profile)).isEqualTo("exec-1");

        SandboxExecutionRequest request = sentRequest();
        assertThat(request.getAttemptId()).isEqualTo("retest:item-1");
        assertThat(request.getIdempotencyKey()).isEqualTo("retest:item-1");
        assertThat(request.getSourceRepo()).isEqualTo("Acme/student-repo");
        assertThat(request.getSourceSha()).isEqualTo(DELIVERED);
        assertThat(request.getTestsRepo()).isEqualTo("Acme/challenge-tests");
        assertThat(request.getTestsSha()).isEqualTo(TESTS);
        assertThat(request.getStudentId()).isEqualTo("student-1");
        assertThat(request.getCourseId()).isEqualTo("cohort-1");
        assertThat(request.getProfileId()).isEqualTo(toolchains.find(ProgrammingLanguage.JAVA).orElseThrow()
                .descriptor().sandboxProfileId());
    }

    @Test
    void aWebChallengeWithoutAPublicationIsNeverSentAsAConsole() {
        challenge = webChallenge("spring-boot");
        RetestSandboxDispatcher web = new RetestSandboxDispatcher(sandbox, new SandboxClientProperties(),
                toolchains, withContract(true), attempt -> Optional.empty());

        assertThatThrownBy(() -> web.dispatch(attempt("https://github.com/Acme/student-repo", "cohort-1", DELIVERED),
                "item-1", profile)).isInstanceOf(WebStackNotDispatchableException.class);
        verify(sandbox, never()).submitExecution(any());
    }

    @Test
    void aWebStackWhoseProfileEqualsTheLanguageProfileIsStillRefusedWithoutItsStacks() {
        challenge = webChallenge("java-web-same-profile");
        RetestSandboxDispatcher web = new RetestSandboxDispatcher(sandbox, new SandboxClientProperties(),
                toolchains, withContract(true), attempt -> Optional.empty());

        assertThatThrownBy(() -> web.dispatch(attempt("https://github.com/Acme/student-repo", "cohort-1", DELIVERED),
                "item-1", profile)).isInstanceOf(WebStackNotDispatchableException.class);
        verify(sandbox, never()).submitExecution(any());
    }

    @Test
    void aPublishedCompositionSendsItsComponentStacksAndTheirProfile() {
        challenge = webChallenge("spring-boot");
        RetestSandboxDispatcher web = new RetestSandboxDispatcher(sandbox, new SandboxClientProperties(),
                toolchains, withContract(true), frozen(component("api", "spring-boot")));

        web.dispatch(attempt("https://github.com/Acme/student-repo", "cohort-1", DELIVERED), "item-1", profile);

        SandboxExecutionRequest request = sentRequest();
        assertThat(request.getProfileId()).isEqualTo("java21-spring");
        assertThat(request.getComponentStacks()).containsExactly(new ComponentStack("api", "spring-boot"));
        assertThat(request.getPublicationId()).isEqualTo(PUBLICATION.toString());
        assertThat(request.getPublicationRevision()).isEqualTo(REVISION);
    }

    @Test
    void aRetestSendsOnlyTheStacksTheEvaluationOfItsTestsCommitDeclares() {
        challenge = webChallenge(null);
        RetestSandboxDispatcher composed = new RetestSandboxDispatcher(sandbox, new SandboxClientProperties(),
                toolchains, withContract(true), frozenDeclaring(TESTS, List.of("api"),
                        component("api", "spring-boot"), component("web", "javascript-frontend")));

        composed.dispatch(attempt("https://github.com/Acme/student-repo", "cohort-1", DELIVERED), "item-1", profile);

        assertThat(sentRequest().getComponentStacks()).containsExactly(new ComponentStack("api", "spring-boot"));
    }

    @Test
    void aRetestAgainstAnotherTestsCommitSendsTheStacksTheEvaluationAtThatCommitDeclares() {
        challenge = webChallenge(null);
        DeclaredComponentsReader reader = (challengeId, testsSha) -> TESTS.equals(testsSha)
                ? Optional.of(List.of("api")) : Optional.empty();
        RetestSandboxDispatcher composed = new RetestSandboxDispatcher(sandbox, new SandboxClientProperties(),
                toolchains, withContract(true, reader), frozenDeclaring("8".repeat(40), List.of("api", "web"),
                        component("api", "spring-boot"), component("web", "javascript-frontend")));

        composed.dispatch(attempt("https://github.com/Acme/student-repo", "cohort-1", DELIVERED), "item-1", profile);

        assertThat(sentRequest().getComponentStacks()).containsExactly(new ComponentStack("api", "spring-boot"));
    }

    @Test
    void aRetestAgainstAnotherTestsCommitSendsEveryStackWhenItsEvaluationCannotBeRead() {
        challenge = webChallenge(null);
        RetestSandboxDispatcher composed = new RetestSandboxDispatcher(sandbox, new SandboxClientProperties(),
                toolchains, withContract(true), frozenDeclaring("8".repeat(40), List.of("api"),
                        component("api", "spring-boot"), component("web", "javascript-frontend")));

        composed.dispatch(attempt("https://github.com/Acme/student-repo", "cohort-1", DELIVERED), "item-1", profile);

        assertThat(sentRequest().getComponentStacks()).containsExactly(new ComponentStack("api", "spring-boot"),
                new ComponentStack("web", "javascript-frontend"));
    }

    @Test
    void aChallengeWithoutAWebStackSendsTheStacksOfItsPublicationAgainstTheCurrentTests() {
        challenge = webChallenge(null);
        RetestSandboxDispatcher composed = new RetestSandboxDispatcher(sandbox, new SandboxClientProperties(),
                toolchains, withContract(true), frozen(component("api", "spring-boot")));

        composed.dispatch(attempt("https://github.com/Acme/student-repo", "cohort-1", DELIVERED), "item-1", profile);

        SandboxExecutionRequest request = sentRequest();
        assertThat(request.getProfileId()).isEqualTo("java21-spring");
        assertThat(request.getComponentStacks()).containsExactly(new ComponentStack("api", "spring-boot"));
        assertThat(request.getTestsSha()).isEqualTo(TESTS);
    }

    @Test
    void aJavaScriptChallengeWithASpringComponentIsRetestedWithVitestAndSendsTheSpringStack() {
        challenge = webChallenge(null);
        RetestSandboxDispatcher composed = new RetestSandboxDispatcher(sandbox, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule(), new JavaScriptToolchainModule())),
                withContract(true), frozen(component("api", "spring-boot")));
        EvaluationProfile javaScript = EvaluationProfile.builder().language(ProgrammingLanguage.JAVASCRIPT).build();

        composed.dispatch(attempt("https://github.com/Acme/student-repo", "cohort-1", DELIVERED), "item-1",
                javaScript);

        SandboxExecutionRequest request = sentRequest();
        assertThat(request.getProfileId()).isEqualTo("node22-vitest");
        assertThat(request.getComponentStacks()).containsExactly(new ComponentStack("api", "spring-boot"));
    }

    @Test
    void aWebStackWhoseContractDeclaresNoProfileIsNeverSentAsAConsole() {
        challenge = webChallenge("web-without-profile");
        RetestSandboxDispatcher web = new RetestSandboxDispatcher(sandbox, new SandboxClientProperties(),
                toolchains, withContract(true), attempt -> Optional.empty());

        assertThatThrownBy(() -> web.dispatch(attempt("https://github.com/Acme/student-repo", "cohort-1", DELIVERED),
                "item-1", profile)).isInstanceOf(WebStackNotDispatchableException.class);
        verify(sandbox, never()).submitExecution(any());
    }

    @Test
    void anAttemptMissingTheDeliveredCommitTheCohortOrTheTestsIsRefusedBeforeSending() {
        assertThatThrownBy(() -> dispatcher.dispatch(attempt("https://github.com/Acme/s", "cohort-1", null), "i",
                profile)).isInstanceOf(InvalidEvaluationRequestException.class);
        assertThatThrownBy(() -> dispatcher.dispatch(attempt("https://github.com/Acme/s", " ", DELIVERED), "i",
                profile)).isInstanceOf(InvalidEvaluationRequestException.class);
        challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .repositoryUrl("https://github.com/Acme/challenge-tests").build();
        assertThatThrownBy(() -> dispatcher.dispatch(attempt("https://github.com/Acme/s", "cohort-1", DELIVERED),
                "i", profile)).isInstanceOf(InvalidEvaluationRequestException.class);
        verify(sandbox, never()).submitExecution(any());
    }

    @Test
    void aLanguageWithoutAToolchainIsRefused() {
        EvaluationProfile unknown = EvaluationProfile.builder().language(ProgrammingLanguage.CSHARP).build();

        assertThatThrownBy(() -> dispatcher.dispatch(attempt("https://github.com/Acme/s", "cohort-1", DELIVERED),
                "i", unknown)).isInstanceOf(InvalidEvaluationRequestException.class);
        verify(sandbox, never()).submitExecution(any());
    }

    @Test
    void aComponentStackOutsideTheContractIsSentAsItIsAndTheSandboxRefusalIsNotSwallowed() {
        when(sandbox.submitExecution(any())).thenThrow(new SandboxRejectedException("STACK_UNKNOWN"));
        RetestSandboxDispatcher dispatcher = new RetestSandboxDispatcher(sandbox, new SandboxClientProperties(),
                toolchains, withContract(true), frozen(component("billing", "cobol-batch")));

        assertThatThrownBy(() -> dispatcher.dispatch(attempt("https://github.com/Acme/student-repo", "cohort-1",
                DELIVERED), "item-1", profile)).isInstanceOf(SandboxRejectedException.class)
                .hasMessageContaining("STACK_UNKNOWN");

        SandboxExecutionRequest request = sentRequest();
        assertThat(request.getProfileId()).isEqualTo("java21-junit");
        assertThat(request.getComponentStacks()).containsExactly(new ComponentStack("billing", "cobol-batch"));
    }

    private SandboxExecutionRequest sentRequest() {
        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        return sent.getValue();
    }

    private PracticalChallengeEntity webChallenge(String stackId) {
        return PracticalChallengeEntity.builder().id("challenge-1")
                .repositoryUrl("https://github.com/Acme/challenge-tests").testsVersionCommitSha(TESTS)
                .stackId(stackId).build();
    }

    private AttemptEntity attempt(String repositoryUrl, String cohort, String delivered) {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").studentId("student-1")
                .courseCohortId(cohort).repositoryUrl(repositoryUrl).practicalChallenge(challenge).build();
        if (delivered != null) {
            attempt.recordSubmission(delivered);
        }
        return attempt;
    }

    private static ComponentStackDispatch withContract(boolean on) {
        return withContract(on, DeclaredComponentsReader.none());
    }

    private static ComponentStackDispatch withContract(boolean on, DeclaredComponentsReader declared) {
        WebStackProperties properties = new WebStackProperties();
        properties.setDispatchComponentStacks(on);
        return new ComponentStackDispatch(properties, id -> switch (id) {
            case "spring-boot" -> Optional.of(new WebStackContract.Stack("spring-boot", "java", "spring_boot", "none",
                    "HTTP_SERVICE", ".", 8080, null, null, null, null, "java21-spring", "PLANNED"));
            case "web-without-profile" -> Optional.of(new WebStackContract.Stack("web-without-profile", "java",
                    "spring_boot", "none", "HTTP_SERVICE", ".", 8080, null, null, null, null, null, "PLANNED"));
            case "java-web-same-profile" -> Optional.of(new WebStackContract.Stack("java-web-same-profile", "java",
                    "spring_boot", "none", "HTTP_SERVICE", ".", 8080, null, null, null, null, "java21-junit",
                    "PLANNED"));
            default -> Optional.empty();
        }, declared);
    }

    private static PublishedCompositionPort frozen(Component... components) {
        CompositionDocument document = new CompositionDocument(CompositionDocument.VERSION, 1, List.of(components));
        return attempt -> Optional.of(new PublishedComposition(PUBLICATION, REVISION, document, Map.of(),
                "frozen-tests-sha"));
    }

    private static PublishedCompositionPort frozenDeclaring(String testsSha, List<String> declared,
            Component... components) {
        CompositionDocument document = new CompositionDocument(CompositionDocument.VERSION, 1, List.of(components));
        return attempt -> Optional.of(new PublishedComposition(PUBLICATION, REVISION, document, Map.of(), testsSha,
                declared));
    }

    private static Component component(String id, String stackId) {
        return new Component(id, "java", "java-21", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, ".",
                List.of(), List.of(), List.of(), stackId, null);
    }
}
