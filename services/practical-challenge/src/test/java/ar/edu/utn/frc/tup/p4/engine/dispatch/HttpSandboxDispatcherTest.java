package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxDispatchStatus;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HttpSandboxDispatcherTest {

    private static final String TEMPLATE_URL = "https://github.com/owner/template";

    private final AttemptJpaRepository attemptRepository = mock(AttemptJpaRepository.class);
    private final SandboxExecutionClient sandboxExecutionClient = mock(SandboxExecutionClient.class);
    private final HttpSandboxDispatcher dispatcher =
            new HttpSandboxDispatcher(attemptRepository, sandboxExecutionClient, new SandboxClientProperties(),
                    new ToolchainRegistry(List.of(new JavaToolchainModule())), passThroughPins(), NO_PUBLICATION);

    private static final PublishedCompositionPort NO_PUBLICATION = attempt -> Optional.empty();

    private static SandboxDispatchPins passThroughPins() {
        SandboxDispatchPins pins = mock(SandboxDispatchPins.class);
        when(pins.pinned(any())).thenAnswer(call -> call.getArgument(0));
        return pins;
    }

    private final List<SourceFile> solutionFiles =
            List.of(SourceFile.builder().path("Solution.java").content("class Solution {}").build());

    @Test
    void csharpDispatchKeepsThePinnedDeliveryTestsAndIdempotencyContract() {
        var settings = new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.Settings();
        settings.setEnabled(true);
        settings.setSandboxProfileId("test-only-dotnet");
        settings.setBaseTemplateRepository("org/test-only-csharp");
        settings.setBaseTemplateCommitSha("a".repeat(40));
        var registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule()),
                ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.of(java.util.Map.of("csharp", settings)));
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, "delivered-sha", "pinned-tests-sha")));
        when(sandboxExecutionClient.submitExecution(any()))
                .thenReturn(SandboxExecutionResult.builder().executionId("exec-csharp").build());
        var profile = ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile.builder()
                .language(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.CSHARP).build();
        var outcome = new HttpSandboxDispatcher(attemptRepository, sandboxExecutionClient, new SandboxClientProperties(),
                registry, passThroughPins(), NO_PUBLICATION).dispatch("attempt-1", List.of(), List.of(), profile);
        ArgumentCaptor<SandboxExecutionRequest> captured = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandboxExecutionClient).submitExecution(captured.capture());
        assertEquals("test-only-dotnet", captured.getValue().getProfileId());
        assertEquals("delivered-sha", captured.getValue().getSourceSha());
        assertEquals("pinned-tests-sha", captured.getValue().getTestsSha());
        assertEquals("attempt-1", captured.getValue().getIdempotencyKey());
        assertEquals("exec-csharp", outcome.getSandboxExecutionId());
    }

    @Test
    void dispatchesJavaScriptWithItsProfileAndConfiguredTestsPath() {
        SandboxClientProperties client = new SandboxClientProperties();
        client.setTestsPath("tests");
        var settings = new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.Settings();
        settings.setEnabled(true);
        settings.setSandboxProfileId("node22-vitest-custom");
        var modules = List.<ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainModule>of(
                new JavaToolchainModule(), new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule());
        var properties = ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.of(
                java.util.Map.of("javascript", settings));
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, "delivered-sha", "pinned-tests-sha")));
        when(sandboxExecutionClient.submitExecution(any(SandboxExecutionRequest.class)))
                .thenReturn(SandboxExecutionResult.builder().executionId("exec-js").build());
        var profile = ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile.builder()
                .language(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVASCRIPT).build();
        new HttpSandboxDispatcher(attemptRepository, sandboxExecutionClient, client,
                new ToolchainRegistry(modules, properties), passThroughPins(), NO_PUBLICATION)
                .dispatch("attempt-1", List.of(), List.of(), profile);
        ArgumentCaptor<SandboxExecutionRequest> captor = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandboxExecutionClient).submitExecution(captor.capture());
        assertEquals("node22-vitest-custom", captor.getValue().getProfileId());
        assertEquals("tests", captor.getValue().getTestsPath());
        assertEquals("pinned-tests-sha", captor.getValue().getTestsSha());
        assertEquals("node22-vitest", new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule()
                .descriptor().sandboxProfileId());
    }

    @Test
    void dispatchesTheExecutionByReferenceWithThePinnedCommits() {
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, "delivered-sha", "pinned-tests-sha")));
        when(sandboxExecutionClient.submitExecution(any(SandboxExecutionRequest.class)))
                .thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        DispatchOutcome outcome = dispatcher.dispatch("attempt-1", solutionFiles, List.of(),
                EvaluationProfiles.advanced());

        assertTrue(outcome.isPending());
        assertEquals("exec-1", outcome.getSandboxExecutionId());
        ArgumentCaptor<SandboxExecutionRequest> captor = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandboxExecutionClient).submitExecution(captor.capture());
        SandboxExecutionRequest sent = captor.getValue();
        assertEquals("attempt-1", sent.getAttemptId());
        assertEquals("java21-junit", sent.getProfileId());
        assertEquals("student-1", sent.getStudentId());
        assertEquals("cohort-1", sent.getCourseId());
        assertEquals("attempt-1", sent.getIdempotencyKey());
        assertEquals("owner/attempt", sent.getSourceRepo());
        assertEquals("delivered-sha", sent.getSourceSha());
        assertEquals("owner/template", sent.getTestsRepo());
        assertEquals("pinned-tests-sha", sent.getTestsSha());
        assertEquals("tests", sent.getTestsPath());
    }

    @Test
    void turnsASandboxOutageIntoAPendingOutcomeWithoutFailing() {
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, "delivered-sha", "pinned-tests-sha")));
        doThrow(new SandboxUnavailableException("down for maintenance"))
                .when(sandboxExecutionClient).submitExecution(any(SandboxExecutionRequest.class));

        DispatchOutcome outcome = dispatcher.dispatch("attempt-1", solutionFiles, List.of(),
                EvaluationProfiles.advanced());

        assertTrue(outcome.isPending());
        assertNull(outcome.getSandboxExecutionId());
    }

    @Test
    void anAcceptedExecutionIsReturnedAsPendingWithTheIdOfThe202() {
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, "delivered-sha", "pinned-tests-sha")));
        when(sandboxExecutionClient.submitExecution(any(SandboxExecutionRequest.class))).thenReturn(
                SandboxExecutionResult.builder().executionId("0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10")
                        .status(SandboxDispatchStatus.QUEUED).queuePosition(3).build());

        DispatchOutcome outcome = dispatcher.dispatch("attempt-1", solutionFiles, List.of(),
                EvaluationProfiles.advanced());

        assertTrue(outcome.isPending());
        assertEquals("0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10", outcome.getSandboxExecutionId());
    }

    @Test
    void theDispatcherIsAsynchronous() {
        assertTrue(dispatcher.isAsynchronous());
    }

    @Test
    void aDeterministicRejectionIsNotSwallowedAsAnOutage() {
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, "delivered-sha", "pinned-tests-sha")));
        doThrow(new SandboxRejectedException("The sandbox rejected the execution (INVALID_PATH)"))
                .when(sandboxExecutionClient).submitExecution(any(SandboxExecutionRequest.class));

        assertThrows(SandboxRejectedException.class,
                () -> dispatcher.dispatch("attempt-1", solutionFiles, List.of(), EvaluationProfiles.advanced()));
    }

    @Test
    void failsClosedWhenTheDeliveredCommitIsMissing() {
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, null, "pinned-tests-sha")));

        assertThrows(InvalidEvaluationRequestException.class,
                () -> dispatcher.dispatch("attempt-1", solutionFiles, List.of(), EvaluationProfiles.advanced()));
        verify(sandboxExecutionClient, never()).submitExecution(any(SandboxExecutionRequest.class));
    }

    @Test
    void failsClosedWhenTheTestsCommitIsNotPinned() {
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, "delivered-sha", " ")));

        assertThrows(InvalidEvaluationRequestException.class,
                () -> dispatcher.dispatch("attempt-1", solutionFiles, List.of(), EvaluationProfiles.advanced()));
        verify(sandboxExecutionClient, never()).submitExecution(any(SandboxExecutionRequest.class));
    }

    @Test
    void failsClosedWhenARepositoryReferenceDoesNotParse() {
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt("not-a-repository", "delivered-sha", "pinned-tests-sha")));

        assertThrows(InvalidEvaluationRequestException.class,
                () -> dispatcher.dispatch("attempt-1", solutionFiles, List.of(), EvaluationProfiles.advanced()));
        verify(sandboxExecutionClient, never()).submitExecution(any(SandboxExecutionRequest.class));
    }

    @Test
    void failsClosedWhenTheAttemptHasNoAuthorizedCohort() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .courseId("course-1")
                .repositoryUrl(TEMPLATE_URL)
                .versionCommitSha("main-head-sha")
                .testsVersionCommitSha("pinned-tests-sha")
                .build();
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .studentId("student-1")
                .practicalChallenge(challenge)
                .repositoryUrl("https://github.com/owner/attempt")
                .build();
        attempt.recordSubmission("delivered-sha");
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));

        assertThrows(InvalidEvaluationRequestException.class,
                () -> dispatcher.dispatch("attempt-1", solutionFiles, List.of(), EvaluationProfiles.advanced()));
        verify(sandboxExecutionClient, never()).submitExecution(any(SandboxExecutionRequest.class));
    }

    private AttemptEntity attempt(String templateUrl, String deliveredSha, String testsSha) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .courseId("course-1")
                .repositoryUrl(templateUrl)
                .versionCommitSha("main-head-sha")
                .testsVersionCommitSha(testsSha)
                .build();
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .studentId("student-1")
                .practicalChallenge(challenge)
                .courseCohortId("cohort-1")
                .repositoryUrl("https://github.com/owner/attempt")
                .build();
        attempt.recordSubmission(deliveredSha);
        return attempt;
    }

    @Test
    void dispatchUsesTheStoredTestCommitAfterTheTeacherChangesTheChallenge() {
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, "delivered-sha", "changed-tests-sha")));
        when(sandboxExecutionClient.submitExecution(any(SandboxExecutionRequest.class)))
                .thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        dispatcher.dispatch("attempt-1", solutionFiles, List.of(), EvaluationProfiles.advanced(), "original-tests-sha");
        ArgumentCaptor<SandboxExecutionRequest> request = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandboxExecutionClient).submitExecution(request.capture());
        assertEquals("original-tests-sha", request.getValue().getTestsSha());
    }

    @Test
    void aPublishedAttemptIsDispatchedWithTheFrozenTestsAndPublicationIdentityWhateverTheModality() {
        UUID publicationId = UUID.fromString("0b7f5a52-8f0e-3c1d-9a44-5d2d6f0e1c11");
        String revision = "b".repeat(64);
        PublishedCompositionPort frozen = attempt -> Optional.of(new PublishedComposition(publicationId, revision,
                null, Map.of(), "frozen-tests-sha"));
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, "delivered-sha", "mutable-draft-tests-sha")));
        when(sandboxExecutionClient.submitExecution(any(SandboxExecutionRequest.class)))
                .thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        new HttpSandboxDispatcher(attemptRepository, sandboxExecutionClient, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), passThroughPins(), frozen)
                .dispatch("attempt-1", solutionFiles, List.of(), EvaluationProfiles.advanced());

        ArgumentCaptor<SandboxExecutionRequest> request = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandboxExecutionClient).submitExecution(request.capture());
        assertEquals("frozen-tests-sha", request.getValue().getTestsSha());
        assertEquals(publicationId.toString(), request.getValue().getPublicationId());
        assertEquals(revision, request.getValue().getPublicationRevision());
    }

    @Test
    void anAttemptOfNoPublicationKeepsTheChallengeTestsAndSendsNoPublicationIdentity() {
        when(attemptRepository.findByIdWithChallenge("attempt-1"))
                .thenReturn(Optional.of(attempt(TEMPLATE_URL, "delivered-sha", "pinned-tests-sha")));
        when(sandboxExecutionClient.submitExecution(any(SandboxExecutionRequest.class)))
                .thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        dispatcher.dispatch("attempt-1", solutionFiles, List.of(), EvaluationProfiles.advanced());

        ArgumentCaptor<SandboxExecutionRequest> request = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandboxExecutionClient).submitExecution(request.capture());
        assertEquals("pinned-tests-sha", request.getValue().getTestsSha());
        assertNull(request.getValue().getPublicationId());
        assertNull(request.getValue().getPublicationRevision());
    }

}
