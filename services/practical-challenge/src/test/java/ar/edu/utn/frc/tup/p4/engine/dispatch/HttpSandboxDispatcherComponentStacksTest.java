package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Which component stacks of the frozen composition reach the Sandbox, and that nothing else changes.
 */
class HttpSandboxDispatcherComponentStacksTest {

    private static final UUID PUBLICATION = UUID.fromString("0b7f5a52-8f0e-3c1d-9a44-5d2d6f0e1c11");

    private static final String REVISION = "b".repeat(64);

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    @Test
    void sendsTheStackOfEveryComponentThatHasOneWhenEnabled() {
        SandboxExecutionRequest sent = dispatch(enabled(true), frozen(component("api", "spring-boot"),
                component("tool", null), component("svc", "aspnet-core")), passThrough());

        assertEquals(List.of(new ComponentStack("api", "spring-boot"), new ComponentStack("svc", "aspnet-core")),
                sent.getComponentStacks());
        assertEquals(PUBLICATION.toString(), sent.getPublicationId());
    }

    @Test
    void sendsNothingWhenDisabledEvenIfTheCompositionHasStacks() {
        SandboxExecutionRequest sent = dispatch(enabled(false), frozen(component("api", "spring-boot")),
                passThrough());

        assertNull(sent.getComponentStacks());
    }

    @Test
    void sendsNothingForALegacyCompositionOrAnUnpinnedAttempt() {
        SandboxExecutionRequest legacy = dispatch(enabled(true), frozen(component("main", null)), passThrough());
        SandboxExecutionRequest unpinned = dispatch(enabled(true), attempt -> Optional.empty(), passThrough());

        assertNull(legacy.getComponentStacks());
        assertNull(unpinned.getComponentStacks());
    }

    @Test
    void theLegacyRequestIsEqualWithAndWithoutTheFeatureOn() {
        PublishedCompositionPort legacy = frozen(component("main", null));
        SandboxExecutionRequest off = dispatch(enabled(false), legacy, passThrough());
        SandboxExecutionRequest on = dispatch(enabled(true), legacy, passThrough());

        assertEquals(off, on, "same content, so the same Idempotency-Key hash");
    }

    @Test
    void aRetryRepeatsTheStacksBecauseTheyComeFromTheImmutablePublication() {
        PublishedCompositionPort frozen = frozen(component("api", "spring-boot"));
        SandboxExecutionRequest first = dispatch(enabled(true), frozen, passThrough());
        SandboxExecutionRequest retry = dispatch(enabled(true), frozen, passThrough());

        assertEquals(first, retry);
        assertEquals(1, retry.getComponentStacks().size());
    }

    @Test
    void omitsTheStacksWhenThePinnedContentNamesAnotherPublication() {
        SandboxDispatchPins pins = mock(SandboxDispatchPins.class);
        when(pins.pinned(any())).thenAnswer(call -> SandboxExecutionRequest.builder().attemptId("attempt-1")
                .profileId("java21-junit").studentId("student-1").courseId("cohort-1")
                .sourceRepo("owner/attempt").sourceSha("delivered-sha").testsRepo("owner/template")
                .testsSha("pinned-tests-sha").testsPath("tests").idempotencyKey("attempt-1")
                .publicationId(UUID.randomUUID().toString()).publicationRevision(REVISION).build());

        SandboxExecutionRequest sent = dispatch(enabled(true), frozen(component("api", "spring-boot")), pins);

        assertNull(sent.getComponentStacks());
    }

    @Test
    void aWebChallengeIsRefusedWhenThePinnedContentCannotCarryItsStacks() {
        SandboxDispatchPins pins = mock(SandboxDispatchPins.class);
        when(pins.pinned(any())).thenAnswer(call -> SandboxExecutionRequest.builder().attemptId("attempt-1")
                .profileId("java21-spring").studentId("student-1").courseId("cohort-1")
                .sourceRepo("owner/attempt").sourceSha("delivered-sha").testsRepo("owner/template")
                .testsSha("pinned-tests-sha").testsPath("tests").idempotencyKey("attempt-1")
                .publicationId(UUID.randomUUID().toString()).publicationRevision(REVISION).build());
        SandboxExecutionClient client = client("spring-boot");
        HttpSandboxDispatcher dispatcher = new HttpSandboxDispatcher(attempts, client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), pins,
                frozen(component("api", "spring-boot")), withContract(true));

        assertThrows(WebStackNotDispatchableException.class,
                () -> dispatcher.dispatch("attempt-1", List.of(), List.of(), EvaluationProfiles.advanced()));

        verify(client, never()).submitExecution(any(SandboxExecutionRequest.class));
    }

    @Test
    void aStackedComponentIsGradedWithTheProfileTheContractDeclaresForItsStack() {
        SandboxExecutionRequest sent = dispatch(withContract(true), frozen(component("api", "spring-boot")),
                passThrough());

        assertEquals("java21-spring", sent.getProfileId());
    }

    @Test
    void aConsoleStackOfTheCompositionNeverDecidesTheProfileOfTheRun() {
        SandboxExecutionRequest sent = dispatch(withContract(true),
                frozen(component("tool", "java-console"), component("api", "spring-boot")), passThrough());

        assertEquals("java21-spring", sent.getProfileId());
    }

    @Test
    void theProfileStaysTheOneOfTheLanguageWhenNoStackTravels() {
        SandboxExecutionRequest disabled = dispatch(withContract(false), frozen(component("api", "spring-boot")),
                passThrough());
        SandboxExecutionRequest unpinned = dispatch(withContract(true), attempt -> Optional.empty(), passThrough());
        SandboxExecutionRequest legacy = dispatch(withContract(true), frozen(component("main", null)), passThrough());

        assertEquals("java21-junit", disabled.getProfileId());
        assertEquals("java21-junit", unpinned.getProfileId());
        assertEquals("java21-junit", legacy.getProfileId());
    }

    @Test
    void aWebStackChallengeWhoseStacksCannotTravelIsNeverRunAsAConsole() {
        SandboxExecutionClient off = refused(withContract(false), frozen(component("api", "spring-boot")),
                "spring-boot");
        SandboxExecutionClient unpublished = refused(withContract(true), attempt -> Optional.empty(), "spring-boot");

        verify(off, never()).submitExecution(any(SandboxExecutionRequest.class));
        verify(unpublished, never()).submitExecution(any(SandboxExecutionRequest.class));
    }

    @Test
    void aWebStackWhoseProfileEqualsTheLanguageProfileIsStillRefusedWithoutItsStacks() {
        SandboxExecutionClient off = refused(withContract(false),
                frozen(component("api", "java-web-same-profile")), "java-web-same-profile");
        SandboxExecutionClient unpublished = refused(withContract(true), attempt -> Optional.empty(),
                "java-web-same-profile");

        verify(off, never()).submitExecution(any(SandboxExecutionRequest.class));
        verify(unpublished, never()).submitExecution(any(SandboxExecutionRequest.class));
    }

    @Test
    void aWebChallengeWithOnlyConsoleStacksIsRefusedBecauseTheProfileIsTheLanguageOne() {
        SandboxExecutionClient consoleStacks = refused(withContract(true), frozen(component("tool", "java-console")),
                "spring-boot");

        verify(consoleStacks, never()).submitExecution(any(SandboxExecutionRequest.class));
    }

    @Test
    void aWebStackChallengeWithItsStacksIsDispatchedAndAConsoleOrUnknownStackIsNotAffected() {
        SandboxExecutionClient web = run(withContract(true), frozen(component("api", "spring-boot")), "spring-boot");
        SandboxExecutionClient console = run(withContract(false), attempt -> Optional.empty(), "java-console");
        SandboxExecutionClient unknown = run(withContract(false), attempt -> Optional.empty(), "not-in-contract");
        SandboxExecutionClient none = run(withContract(false), attempt -> Optional.empty(), null);

        verify(web).submitExecution(any(SandboxExecutionRequest.class));
        verify(console).submitExecution(any(SandboxExecutionRequest.class));
        verify(unknown).submitExecution(any(SandboxExecutionRequest.class));
        verify(none).submitExecution(any(SandboxExecutionRequest.class));
    }

    @Test
    void aJavaScriptChallengeWithASpringComponentAsksForVitestAndSendsTheSpringStack() {
        SandboxExecutionClient client = client(null);
        new HttpSandboxDispatcher(attempts, client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule(), new JavaScriptToolchainModule())),
                passThrough(), frozen(component("api", "spring-boot")), withContract(true))
                .dispatch("attempt-1", List.of(), List.of(), javaScriptProfile());
        ArgumentCaptor<SandboxExecutionRequest> captor = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(captor.capture());

        assertEquals("node22-vitest", captor.getValue().getProfileId());
        assertEquals(List.of(new ComponentStack("api", "spring-boot")), captor.getValue().getComponentStacks());
    }

    @Test
    void aJavaChallengeWithAJavaScriptConsoleComponentKeepsTheJavaProfileAndSendsTheConsoleStack() {
        SandboxExecutionRequest sent = dispatch(withContract(true), frozen(component("api", null),
                new Component("scripts", "javascript", "node-22", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE,
                        "components/scripts", List.of(), List.of(), List.of(), "javascript-console", null)),
                passThrough());

        assertEquals("java21-junit", sent.getProfileId());
        assertEquals(List.of(new ComponentStack("scripts", "javascript-console")), sent.getComponentStacks());
    }

    @Test
    void aComponentStackOutsideTheContractIsSentAsItIsAndTheSandboxRefusalIsNotSwallowed() {
        SandboxExecutionClient client = client(null);
        when(client.submitExecution(any(SandboxExecutionRequest.class)))
                .thenThrow(new SandboxRejectedException("STACK_UNKNOWN"));
        HttpSandboxDispatcher dispatcher = new HttpSandboxDispatcher(attempts, client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), passThrough(),
                frozen(component("billing", "cobol-batch")), withContract(true));

        assertThrows(SandboxRejectedException.class,
                () -> dispatcher.dispatch("attempt-1", List.of(), List.of(), EvaluationProfiles.advanced()));

        ArgumentCaptor<SandboxExecutionRequest> captor = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(captor.capture());
        assertEquals("java21-junit", captor.getValue().getProfileId());
        assertEquals(List.of(new ComponentStack("billing", "cobol-batch")), captor.getValue().getComponentStacks());
    }

    private static EvaluationProfile javaScriptProfile() {
        return EvaluationProfile.builder().id("advanced").language(ProgrammingLanguage.JAVASCRIPT).build();
    }

    private SandboxExecutionRequest dispatch(ComponentStackDispatch stacks, PublishedCompositionPort published,
            SandboxDispatchPins pins) {
        SandboxExecutionClient client = run(stacks, published, passThroughOr(pins), null);
        ArgumentCaptor<SandboxExecutionRequest> captor = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(captor.capture());
        return captor.getValue();
    }

    private SandboxExecutionClient run(ComponentStackDispatch stacks, PublishedCompositionPort published,
            String stackId) {
        return run(stacks, published, passThrough(), stackId);
    }

    private SandboxDispatchPins passThroughOr(SandboxDispatchPins pins) {
        return pins;
    }

    private SandboxExecutionClient run(ComponentStackDispatch stacks, PublishedCompositionPort published,
            SandboxDispatchPins pins, String stackId) {
        SandboxExecutionClient client = client(stackId);
        new HttpSandboxDispatcher(attempts, client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), pins, published, stacks)
                .dispatch("attempt-1", List.of(), List.of(), EvaluationProfiles.advanced());
        return client;
    }

    private SandboxExecutionClient refused(ComponentStackDispatch stacks, PublishedCompositionPort published,
            String stackId) {
        SandboxExecutionClient client = client(stackId);
        HttpSandboxDispatcher dispatcher = new HttpSandboxDispatcher(attempts, client,
                new SandboxClientProperties(), new ToolchainRegistry(List.of(new JavaToolchainModule())),
                passThrough(), published, stacks);
        assertThrows(WebStackNotDispatchableException.class,
                () -> dispatcher.dispatch("attempt-1", List.of(), List.of(), EvaluationProfiles.advanced()));
        return client;
    }

    private SandboxExecutionClient client(String stackId) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .courseId("course-1").repositoryUrl("https://github.com/owner/template").stackId(stackId)
                .versionCommitSha("main-head-sha").testsVersionCommitSha("pinned-tests-sha").build();
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").studentId("student-1")
                .practicalChallenge(challenge).courseCohortId("cohort-1")
                .repositoryUrl("https://github.com/owner/attempt").build();
        attempt.recordSubmission("delivered-sha");
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));
        SandboxExecutionClient client = mock(SandboxExecutionClient.class);
        when(client.submitExecution(any(SandboxExecutionRequest.class)))
                .thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());
        return client;
    }

    private static SandboxDispatchPins passThrough() {
        SandboxDispatchPins pins = mock(SandboxDispatchPins.class);
        when(pins.pinned(any())).thenAnswer(call -> call.getArgument(0));
        return pins;
    }

    private static ComponentStackDispatch withContract(boolean on) {
        WebStackProperties properties = new WebStackProperties();
        properties.setDispatchComponentStacks(on);
        return new ComponentStackDispatch(properties, id -> switch (id) {
            case "spring-boot" -> Optional.of(new WebStackContract.Stack("spring-boot", "java", "spring_boot", "none",
                    "HTTP_SERVICE", ".", 8080, null, null, null, null, "java21-spring", "PLANNED"));
            case "java-console" -> Optional.of(new WebStackContract.Stack("java-console", "java", "none", "none",
                    "CONSOLE", null, null, null, null, null, null, "java21-junit", "LEGACY"));
            case "javascript-console" -> Optional.of(new WebStackContract.Stack("javascript-console", "javascript",
                    "none", "none", "CONSOLE", null, null, null, null, null, null, "node22-vitest", "PLANNED"));
            case "java-web-same-profile" -> Optional.of(new WebStackContract.Stack("java-web-same-profile", "java",
                    "spring_boot", "none", "HTTP_SERVICE", ".", 8080, null, null, null, null, "java21-junit",
                    "PLANNED"));
            default -> Optional.empty();
        });
    }

    private static ComponentStackDispatch enabled(boolean on) {
        WebStackProperties properties = new WebStackProperties();
        properties.setDispatchComponentStacks(on);
        return new ComponentStackDispatch(properties);
    }

    private static PublishedCompositionPort frozen(Component... components) {
        CompositionDocument document = new CompositionDocument(CompositionDocument.VERSION, 1, List.of(components));
        return attempt -> Optional.of(new PublishedComposition(PUBLICATION, REVISION, document, Map.of(),
                "frozen-tests-sha"));
    }

    private static Component component(String id, String stackId) {
        return new Component(id, "java", "java-21", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, ".",
                List.of(), List.of(), List.of(), stackId, null);
    }
}
