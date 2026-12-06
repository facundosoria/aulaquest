package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.input.SandboxRequestMapper;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.EngineInputNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvaluationServiceTest {

    private static final String ATTEMPT_ID = "attempt-1";

    private static final String STUDENT = "student-1";

    /**
     * Id of the correction the asynchronous tests store.
     */
    private static final UUID CORRECTION_ID = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    @Mock
    private AttemptJpaRepository attemptRepository;

    @Mock
    private InstructorTestFilesProvider testFilesProvider;

    @Mock
    private TeachingCourseAccessPolicy teachingAccess;

    @Mock
    private EvaluationRubricService profileProvider;

    @Mock
    private EngineService engineService;

    @Mock
    private WorkspaceService workspaceService;

    @Mock
    private AttemptTemplateBindingService templateBindings;

    @Mock
    private BugFixGrading bugFixGrading;

    @Mock
    private EngineCorrectionWriter correctionWriter;

    private EvaluationService service;

    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        service = new EvaluationService(attemptRepository, new SandboxRequestMapper(new ToolchainRegistry(List.of(new JavaToolchainModule()))),
                new AttemptReadAccessPolicy(teachingAccess),
                testFilesProvider, profileProvider, engineService, templateBindings, bugFixGrading, workspaceService,
                correctionWriter, transactions());
        attempt = attemptOf(null);
        lenient().when(workspaceService.getFrozenSubmissionFiles(any()))
                .thenReturn(List.of(new WorkspaceFile("Suma.java", "class Suma {}")));
        lenient().when(bugFixGrading.apply(any(), any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
    }

    @Test
    void evaluatesWithTheDefaultProfileWhenTheRequestNamesNone() {
        EvaluationProfile profile = EvaluationProfiles.introductory();
        List<FileContent> testFiles = List.of(testFile());
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(profile);
        when(testFilesProvider.fetchTestFiles("challenge-1")).thenReturn(testFiles);
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(completedResult());

        EvaluationResponse response = service.evaluate(request(null, ProgrammingLanguage.JAVA), STUDENT, true);

        assertEquals("introductory", response.getProfileId());
        assertEquals(EngineResultStatus.COMPLETED, response.getStatus());
        assertEquals(1, response.getDimensions().size());
        assertEquals(DimensionType.CORRECTNESS, response.getDimensions().get(0).getDimension());
        ArgumentCaptor<List<SourceFile>> files = ArgumentCaptor.captor();
        verify(engineService).evaluate(eq(ATTEMPT_ID), files.capture(), any(), any());
        assertEquals("Main.java", files.getValue().get(0).getPath());
    }

    @Test
    void storesTheCorrectionOfAFinalEvaluation() {
        givenTheAttempt();
        givenAnAdvancedProfileAndTests();
        EngineResult result = completedResult();
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(result);

        service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        verify(correctionWriter).save(attempt, EvaluationProfiles.advanced(), result);
    }

    @Test
    void storesTheCorrectionOfASolutionThatDoesNotCompile() {
        givenTheAttempt();
        givenAnAdvancedProfileAndTests();
        EngineResult result = EngineResult.builder()
                .status(EngineResultStatus.NO_COMPILE).dimensionResults(List.of()).feedback(List.of()).build();
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(result);

        service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        verify(correctionWriter).save(eq(attempt), any(), eq(result));
    }

    @Test
    void doesNotStoreAnEvaluationStillWaitingForTheSandbox() {
        givenTheAttempt();
        givenAnAdvancedProfileAndTests();
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(EngineResult.builder()
                .status(EngineResultStatus.PARTIAL_PENDING)
                .dimensionResults(List.of())
                .feedback(List.of("pending"))
                .build());

        EvaluationResponse response = service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, response.getStatus());
        assertNull(response.getQuality());
        assertNull(response.getTestsPassed());
        verify(correctionWriter, never()).save(any(), any(), any());
    }

    @Test
    void aRefactoringAttemptWithoutAPinnedBaselineIsRefused() {
        service.setRefactoringGrading(mock(ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading.class));
        attempt = AttemptEntity.builder().id(ATTEMPT_ID).studentId(STUDENT).courseCohortId("cohort-1")
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1")
                        .versionCommitSha("a".repeat(40)).testsVersionCommitSha("b".repeat(40))
                        .challengeType(ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder()
                                .id("java-refactoring-v1").build())
                        .build())
                .build();
        givenTheAttempt();
        when(engineService.isAsynchronous()).thenReturn(true);
        when(templateBindings.templateVersion(attempt)).thenReturn("a".repeat(40));
        lenient().when(templateBindings.refactoringTestsCommitSha(attempt)).thenReturn(null);
        lenient().when(templateBindings.refactoringBaselineId(attempt)).thenReturn(null);

        assertThrows(ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException.class,
                () -> service.evaluate(request(null, ProgrammingLanguage.JAVA), STUDENT, true));
    }

    @Test
    void aProfessorOfTheAttemptsCourseEvaluatesIt() {
        givenTheAttempt();
        givenAnAdvancedProfileAndTests();
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(true);
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(completedResult());

        EvaluationResponse response = service.evaluate(request("advanced", ProgrammingLanguage.JAVA), "teacher-1", false);

        assertEquals("advanced", response.getProfileId());
    }

    @Test
    void aProfessorOfAnotherCourseIsDenied() {
        givenTheAttempt();
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(false);

        assertThrows(AssessmentAccessDeniedException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), "teacher-1", false));
    }

    @Test
    void aProfessorWhoOwnsTheAttemptStillNeedsATeachingAssignment() {
        givenTheAttempt();

        assertThrows(AssessmentAccessDeniedException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, false));

        verifyNoInteractions(engineService, correctionWriter);
    }

    @Test
    void aProfessorIsDeniedWhenTheAttemptHasNoCohort() {
        attempt = AttemptEntity.builder().id(ATTEMPT_ID).studentId(STUDENT)
                .practicalChallenge(challengeOf(null)).build();
        givenTheAttempt();

        assertThrows(AssessmentAccessDeniedException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), "teacher-1", false));
        verify(teachingAccess).isActiveTeacherOf("teacher-1", null);
    }

    @Test
    void treatsABlankProfileIdAsAbsent() {
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.introductory());
        when(testFilesProvider.fetchTestFiles("challenge-1")).thenReturn(List.of(testFile()));
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(completedResult());

        assertEquals("introductory",
                service.evaluate(request("  ", ProgrammingLanguage.JAVA), STUDENT, true).getProfileId());
    }

    @Test
    void acceptsTheVariantRowOrItsMotorIdOfAnAttemptAndRejectsAThirdChallenge() {
        attempt = AttemptEntity.builder().id(ATTEMPT_ID).studentId(STUDENT).courseCohortId("cohort-1")
                .practicalChallenge(PracticalChallengeEntity.builder().id("variant-1").challengeId("challenge-1")
                        .build())
                .build();
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.introductory());
        when(testFilesProvider.fetchTestFiles("variant-1")).thenReturn(List.of(testFile()));
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(completedResult());

        assertEquals("introductory",
                service.evaluate(requestNaming("challenge-1", "introductory"), STUDENT, true).getProfileId());
        assertEquals("introductory",
                service.evaluate(requestNaming("variant-1", "introductory"), STUDENT, true).getProfileId());
        assertThrows(InvalidEvaluationRequestException.class,
                () -> service.evaluate(requestNaming("other-challenge", "introductory"), STUDENT, true));
    }

    @Test
    void rejectsARequestThatNamesAnotherChallengeBeforeTouchingItsTests() {
        givenTheAttempt();
        EvaluationRequest other = requestNaming("other-challenge", "advanced");

        InvalidEvaluationRequestException rejected = assertThrows(InvalidEvaluationRequestException.class,
                () -> service.evaluate(other, STUDENT, true));

        assertTrue(rejected.getMessage().contains("other-challenge"));
        verify(testFilesProvider, never()).fetchTestFiles(any());
        verify(engineService, never()).evaluate(any(), any(), any(), any());
    }

    @Test
    void gradesWithTheTestsOfTheAttemptsChallengeWhenTheRequestNamesNone() {
        givenTheAttempt();
        givenAnAdvancedProfileAndTests();
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(completedResult());

        service.evaluate(requestNaming(null, "advanced"), STUDENT, true);

        verify(testFilesProvider).fetchTestFiles("challenge-1");
    }

    @Test
    void theChallengesOwnProfileWinsOverTheOneTheRequestNames() {
        attempt = attemptOf("advanced");
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.advanced());
        when(testFilesProvider.fetchTestFiles("challenge-1")).thenReturn(List.of(testFile()));
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(completedResult());

        EvaluationResponse response = service.evaluate(request("introductory", ProgrammingLanguage.JAVA), STUDENT, true);

        assertEquals("advanced", response.getProfileId());
        verify(profileProvider).forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA);
    }

    @Test
    void usesTheServerPinnedRubricRegardlessOfTheRequestedProfile() {
        givenTheAttempt();
        givenAnAdvancedProfileAndTests();
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(completedResult());

        assertEquals("advanced", service.evaluate(request("introductory", ProgrammingLanguage.JAVA), STUDENT, true)
                .getProfileId());
    }

    @Test
    void failsWhenTheAttemptDoesNotExist() {
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThrows(AttemptNotFoundException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true));
        verify(engineService, never()).evaluate(any(), any(), any(), any());
    }

    @Test
    void aStudentCannotEvaluateAnAttemptOfSomeoneElse() {
        givenTheAttempt();

        assertThrows(AttemptNotFoundException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), "another-student", true));
        verify(engineService, never()).evaluate(any(), any(), any(), any());
        verify(correctionWriter, never()).save(any(), any(), any());
    }

    @Test
    void failsWhenTheProfileIsUnknown() {
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenThrow(
                new ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException("Unavailable rubric"));

        assertThrows(ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException.class,
                () -> service.evaluate(request("missing", ProgrammingLanguage.JAVA), STUDENT, true));
        verify(engineService, never()).evaluate(any(), any(), any(), any());
    }

    @Test
    void failsWhenTheChallengeHasNoTests() {
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.advanced());
        when(testFilesProvider.fetchTestFiles("challenge-1")).thenReturn(List.of());

        assertThrows(EngineInputNotFoundException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true));
    }

    @Test
    void failsWhenTheProfileDoesNotSupportTheRequestedLanguage() {
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenThrow(
                new ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException("Unsupported language"));

        assertThrows(ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException.class,
                () -> service.evaluate(request("other", ProgrammingLanguage.JAVA), STUDENT, true));
    }

    @Test
    void failsWhenTheSnapshotIsInvalidBeforeResolvingAnythingElse() {
        givenTheAttempt();
        EvaluationRequest noCode = EvaluationRequest.builder()
                .submissionId(ATTEMPT_ID).challengeId("challenge-1").language(ProgrammingLanguage.JAVA).build();

        assertThrows(InvalidEvaluationRequestException.class, () -> service.evaluate(noCode, STUDENT, true));
        verify(profileProvider, never()).forEvaluation(any(), any());
    }

    @Test
    void inAsynchronousModeItStoresAPartialCorrectionThenDispatchesAndDoesNotNeedTests() {
        service = new EvaluationService(attemptRepository, new SandboxRequestMapper(new ToolchainRegistry(List.of(new JavaToolchainModule()))),
                new AttemptReadAccessPolicy(teachingAccess),
                testFilesProvider, profileProvider, engineService, templateBindings, bugFixGrading, workspaceService,
                correctionWriter, transactions());
        EngineResult partial = pendingResult();
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.advanced());
        when(engineService.isAsynchronous()).thenReturn(true);
        when(engineService.evaluateStatic(any(), any())).thenReturn(partial);
        when(engineService.dispatchOnly(any(), any(), any())).thenReturn(DispatchOutcome.pending());

        EvaluationResponse response = service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, response.getStatus());
        assertNull(response.getQuality());
        InOrder inOrder = inOrder(correctionWriter, engineService);
        inOrder.verify(correctionWriter).save(attempt, EvaluationProfiles.advanced(), partial);
        inOrder.verify(engineService).dispatchOnly(eq(ATTEMPT_ID), any(), eq(EvaluationProfiles.advanced()));
        verify(engineService, never()).evaluate(any(), any(), any(), any());
    }

    @Test
    void inAsynchronousModeTheIdOfTheSandboxRunIsWrittenInThePendingExecution() {
        givenAnAsynchronousEvaluationStoredAs(ExecutionEntity.builder().build());
        when(engineService.dispatchOnly(any(), any(), any())).thenReturn(DispatchOutcome.pending("run-42"));

        service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        verify(correctionWriter).recordSandboxExecutionId(CORRECTION_ID, "run-42");
    }

    @Test
    void aRepeatedHandOverReusesTheCorrectionAlreadyWaitingForItsRunAndDispatchesNothing() {
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.advanced());
        when(engineService.isAsynchronous()).thenReturn(true);
        when(engineService.evaluateStatic(any(), any())).thenReturn(pendingResult());
        ExecutionEntity running = ExecutionEntity.builder().sandboxExecutionId("run-42").build();
        when(correctionWriter.lockAndFindInFlight(ATTEMPT_ID)).thenReturn(Optional.of(
                EngineCorrectionEntity.builder().id(CORRECTION_ID).execution(running).build()));

        EvaluationResponse response = service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, response.getStatus());
        verify(correctionWriter, never()).save(any(), any(), any());
        verify(engineService, never()).dispatchOnly(any(), any(), any());
        verify(correctionWriter, never()).recordSandboxExecutionId(any(), any());
    }

    @Test
    void aRepeatedHandOverCompletesTheWaitingCorrectionThatNeverGotARunInsteadOfStoringAnother() {
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.advanced());
        when(engineService.isAsynchronous()).thenReturn(true);
        when(engineService.evaluateStatic(any(), any())).thenReturn(pendingResult());
        when(engineService.dispatchOnly(any(), any(), any())).thenReturn(DispatchOutcome.pending("run-42"));
        when(correctionWriter.lockAndFindInFlight(ATTEMPT_ID)).thenReturn(Optional.of(EngineCorrectionEntity.builder()
                .id(CORRECTION_ID).execution(ExecutionEntity.builder().build()).build()));

        service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        verify(correctionWriter, never()).save(any(), any(), any());
        verify(correctionWriter).recordSandboxExecutionId(CORRECTION_ID, "run-42");
    }

    @Test
    void inAsynchronousModeAnOutcomeWithoutAnIdLeavesThePendingExecutionWithoutOne() {
        givenAnAsynchronousEvaluationStoredAs(ExecutionEntity.builder().build());
        when(engineService.dispatchOnly(any(), any(), any())).thenReturn(DispatchOutcome.pending(null));

        service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        verify(correctionWriter, never()).recordSandboxExecutionId(any(), any());
    }

    @Test
    void aFailureHandingTheSolutionToTheSandboxLeavesThePendingExecutionWithoutAnId() {
        givenAnAsynchronousEvaluationStoredAs(ExecutionEntity.builder().build());
        when(engineService.dispatchOnly(any(), any(), any())).thenThrow(new IllegalStateException("sender down"));

        EvaluationResponse response = service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, response.getStatus());
        verify(correctionWriter, never()).recordSandboxExecutionId(any(), any());
    }

    @Test
    void aFailureHandingTheSolutionToTheSandboxLeavesTheEvaluationPartial() {
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.advanced());
        when(engineService.isAsynchronous()).thenReturn(true);
        when(engineService.evaluateStatic(any(), any())).thenReturn(pendingResult());
        doThrow(new IllegalStateException("sender down")).when(engineService).dispatchOnly(any(), any(), any());

        EvaluationResponse response = service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, response.getStatus());
        verify(correctionWriter).save(any(), any(), any());
    }

    @Test
    void inSynchronousModeWithoutTestFilesTheChallengeTestsAreNotFound() {
        service = new EvaluationService(attemptRepository, new SandboxRequestMapper(new ToolchainRegistry(List.of(new JavaToolchainModule()))),
                new AttemptReadAccessPolicy(teachingAccess),
                testFilesProvider, profileProvider, engineService, templateBindings, bugFixGrading, workspaceService,
                correctionWriter, transactions());
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.advanced());

        assertThrows(EngineInputNotFoundException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true));
    }

    @Test
    void inAsynchronousModeTheDeliveredCommitIsGradedAndTheClientFilesAreIgnored() {
        givenAnAsynchronousEvaluationStoredAs(ExecutionEntity.builder().build());
        EvaluationRequest forged = EvaluationRequest.builder().submissionId(ATTEMPT_ID).challengeId("challenge-1")
                .language(ProgrammingLanguage.JAVA).code("class Forged { /* always passes */ }").build();

        service.evaluate(forged, STUDENT, true);

        ArgumentCaptor<List<SourceFile>> analysed = ArgumentCaptor.forClass(List.class);
        verify(engineService).evaluateStatic(analysed.capture(), any());
        assertEquals(List.of("Suma.java"), analysed.getValue().stream().map(SourceFile::getPath).toList());
        assertEquals("class Suma {}", analysed.getValue().get(0).getContent());
        verify(engineService).dispatchOnly(eq(ATTEMPT_ID), eq(analysed.getValue()), any());
    }

    @Test
    void inAsynchronousModeARequestWithoutCodeIsAccepted() {
        givenAnAsynchronousEvaluationStoredAs(ExecutionEntity.builder().build());
        EvaluationRequest bare = EvaluationRequest.builder().submissionId(ATTEMPT_ID).challengeId("challenge-1")
                .language(ProgrammingLanguage.JAVA).build();

        EvaluationResponse response = service.evaluate(bare, STUDENT, true);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, response.getStatus());
    }

    @Test
    void inAsynchronousModeAnAttemptWithoutFrozenSubmissionStoresAndPinsNothing() {
        givenTheAttempt();
        when(engineService.isAsynchronous()).thenReturn(true);
        when(workspaceService.getFrozenSubmissionFiles(any()))
                .thenThrow(new RepositoryConflictException("The attempt has no frozen submission"));

        assertThrows(RepositoryConflictException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true));

        verify(profileProvider, never()).forEvaluation(any(), any());
        verify(correctionWriter, never()).save(any(), any(), any());
        verify(engineService, never()).evaluateStatic(any(), any());
        verify(engineService, never()).dispatchOnly(any(), any(), any());
    }

    @Test
    void inAsynchronousModeAProviderOutageStoresAndPinsNothing() {
        givenTheAttempt();
        when(engineService.isAsynchronous()).thenReturn(true);
        when(workspaceService.getFrozenSubmissionFiles(any()))
                .thenThrow(new ProviderTransientException("provider down"));

        assertThrows(ProviderTransientException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true));

        verify(profileProvider, never()).forEvaluation(any(), any());
        verify(correctionWriter, never()).save(any(), any(), any());
    }

    @Test
    void inAsynchronousModeADeliveryWithNoSolutionFilesIsRejectedBeforeStoringAnything() {
        givenTheAttempt();
        when(engineService.isAsynchronous()).thenReturn(true);
        when(workspaceService.getFrozenSubmissionFiles(any())).thenReturn(List.of());

        assertThrows(InvalidEvaluationRequestException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true));

        verify(profileProvider, never()).forEvaluation(any(), any());
        verify(correctionWriter, never()).save(any(), any(), any());
    }

    @Test
    void inAsynchronousModeADeliveryWithAnUnsafePathIsRejectedBeforeStoringAnything() {
        givenTheAttempt();
        when(engineService.isAsynchronous()).thenReturn(true);
        when(workspaceService.getFrozenSubmissionFiles(any()))
                .thenReturn(List.of(new WorkspaceFile("../escape/Suma.java", "x")));

        assertThrows(InvalidEvaluationRequestException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true));

        verify(correctionWriter, never()).save(any(), any(), any());
    }

    @Test
    void inAsynchronousModeADeliveryOverTheFileLimitIsRejectedBeforeStoringAnything() {
        givenTheAttempt();
        when(engineService.isAsynchronous()).thenReturn(true);
        when(workspaceService.getFrozenSubmissionFiles(any())).thenReturn(java.util.stream.IntStream.range(0, 501)
                .mapToObj(i -> new WorkspaceFile("F" + i + ".java", "class F" + i + " {}")).toList());

        assertThrows(InvalidEvaluationRequestException.class,
                () -> service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true));

        verify(correctionWriter, never()).save(any(), any(), any());
    }

    @Test
    void inSynchronousModeTheFrozenSubmissionIsNotConsulted() {
        givenTheAttempt();
        givenAnAdvancedProfileAndTests();
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(completedResult());

        service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        verify(workspaceService, never()).getFrozenSubmissionFiles(any());
    }

    @Test
    void storesTheCorrectionProducedByBugFixGrading() {
        givenTheAttempt();
        givenAnAdvancedProfileAndTests();
        EngineResult computed = completedResult();
        EngineResult graded = computed.toBuilder().quality(BigDecimal.ZERO).build();
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(computed);
        when(bugFixGrading.apply(eq(attempt.getPracticalChallenge()), eq(computed), any())).thenReturn(graded);

        service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        verify(correctionWriter).save(attempt, EvaluationProfiles.advanced(), graded);
    }

    @Test
    void asynchronousBugFixEvaluationPersistsTheSelectedBaselineReferences() {
        String templateSha = "a".repeat(40);
        String testsSha = "b".repeat(40);
        var challenge = bugFixChallenge(templateSha, testsSha);
        attempt = AttemptEntity.builder().id(ATTEMPT_ID).studentId(STUDENT).courseCohortId("cohort-1")
                .practicalChallenge(challenge).build();
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA))
                .thenReturn(EvaluationProfiles.advanced());
        when(engineService.isAsynchronous()).thenReturn(true);
        when(templateBindings.templateVersion(attempt)).thenReturn(templateSha);
        when(engineService.dispatchOnly(any(), any(), any(), eq(testsSha))).thenReturn(DispatchOutcome.pending());
        when(engineService.evaluateStatic(any(), any())).thenAnswer(invocation -> {
            challenge.recordTestsVersionCommitSha("changed-tests");
            return pendingResult();
        });
        when(bugFixGrading.pinBaseline(challenge, templateSha, testsSha))
                .thenReturn("00000000-0000-0000-0000-000000000001");

        service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        ArgumentCaptor<EngineResult> result = ArgumentCaptor.forClass(EngineResult.class);
        verify(correctionWriter).save(eq(attempt), eq(EvaluationProfiles.advanced()), result.capture());
        assertEquals(templateSha, result.getValue().getEvaluatedTemplateCommitSha());
        assertEquals(testsSha, result.getValue().getEvaluatedTestsCommitSha());
        assertEquals("00000000-0000-0000-0000-000000000001", result.getValue().getEvaluatedBaselineId());
        verify(engineService).dispatchOnly(eq(ATTEMPT_ID), any(), any(), eq(testsSha));
    }

    @Test
    void asynchronousBugFixEvaluationUsesTheBaselineBoundToTheAttempt() {
        String templateSha = "a".repeat(40);
        String testsSha = "b".repeat(40);
        var challenge = bugFixChallenge(templateSha, testsSha);
        attempt = AttemptEntity.builder().id(ATTEMPT_ID).studentId(STUDENT).courseCohortId("cohort-1")
                .practicalChallenge(challenge).build();
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA))
                .thenReturn(EvaluationProfiles.advanced());
        when(engineService.isAsynchronous()).thenReturn(true);
        when(templateBindings.templateVersion(attempt)).thenReturn(templateSha);
        when(templateBindings.bugFixBaselineId(attempt))
                .thenReturn(UUID.fromString("00000000-0000-0000-0000-000000000002"));
        when(engineService.dispatchOnly(any(), any(), any(), eq(testsSha))).thenReturn(DispatchOutcome.pending());
        when(engineService.evaluateStatic(any(), any())).thenReturn(pendingResult());
        when(bugFixGrading.baselineForAttempt("00000000-0000-0000-0000-000000000002", challenge, templateSha))
                .thenReturn(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineView.builder()
                        .testsCommitSha(testsSha).build());

        service.evaluate(request("advanced", ProgrammingLanguage.JAVA), STUDENT, true);

        ArgumentCaptor<EngineResult> result = ArgumentCaptor.forClass(EngineResult.class);
        verify(correctionWriter).save(eq(attempt), any(), result.capture());
        assertEquals("00000000-0000-0000-0000-000000000002", result.getValue().getEvaluatedBaselineId());
        assertEquals(testsSha, result.getValue().getEvaluatedTestsCommitSha());
        verify(engineService).dispatchOnly(eq(ATTEMPT_ID), any(), any(), eq(testsSha));
    }

    private PracticalChallengeEntity bugFixChallenge(String templateSha, String testsSha) {
        return PracticalChallengeEntity.builder().id("challenge-1").versionCommitSha(templateSha)
                .testsVersionCommitSha(testsSha)
                .challengeType(ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder()
                        .id("java-bug-fixing-v1").build())
                .build();
    }

    private TransactionTemplate transactions() {
        return new TransactionTemplate(mock(PlatformTransactionManager.class));
    }

    private void givenAnAsynchronousEvaluationStoredAs(ExecutionEntity execution) {
        givenTheAttempt();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.advanced());
        when(engineService.isAsynchronous()).thenReturn(true);
        when(engineService.evaluateStatic(any(), any())).thenReturn(pendingResult());
        when(correctionWriter.save(any(), any(), any()))
                .thenReturn(EngineCorrectionEntity.builder().id(CORRECTION_ID).execution(execution).build());
    }

    private EngineResult pendingResult() {
        return EngineResult.builder()
                .status(EngineResultStatus.PARTIAL_PENDING)
                .dimensionResults(List.of())
                .feedback(List.of("pending"))
                .build();
    }

    private static FileContent testFile() {
        return FileContent.builder().path("src/test/java/SumaTest.java").content("class SumaTest {}").build();
    }

    private void givenTheAttempt() {
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
    }

    private AttemptEntity attemptOf(String challengeProfileName) {
        return AttemptEntity.builder().id(ATTEMPT_ID).studentId(STUDENT).courseCohortId("cohort-1")
                .practicalChallenge(challengeOf(challengeProfileName)).build();
    }

    private static PracticalChallengeEntity challengeOf(String evaluationProfileName) {
        return PracticalChallengeEntity.builder().id("challenge-1").evaluationProfileName(evaluationProfileName)
                .build();
    }

    private void givenAnAdvancedProfileAndTests() {
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).thenReturn(EvaluationProfiles.advanced());
        when(testFilesProvider.fetchTestFiles("challenge-1")).thenReturn(List.of(testFile()));
    }

    private EvaluationRequest request(String profileId, ProgrammingLanguage language) {
        return EvaluationRequest.builder()
                .submissionId(ATTEMPT_ID)
                .challengeId("challenge-1")
                .language(language)
                .code("class Main {}")
                .profileId(profileId)
                .build();
    }

    private EvaluationRequest requestNaming(String challengeId, String profileId) {
        return EvaluationRequest.builder()
                .submissionId(ATTEMPT_ID)
                .challengeId(challengeId)
                .language(ProgrammingLanguage.JAVA)
                .code("class Main {}")
                .profileId(profileId)
                .build();
    }

    private EngineResult completedResult() {
        return EngineResult.builder()
                .status(EngineResultStatus.COMPLETED)
                .quality(BigDecimal.valueOf(100))
                .dimensionResults(List.of(DimensionResult.builder()
                        .dimensionType(DimensionType.CORRECTNESS)
                        .source(EvaluationSource.SANDBOX)
                        .state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(100))
                        .weight(BigDecimal.valueOf(100))
                        .contribution(BigDecimal.valueOf(100))
                        .build()))
                .feedback(List.of("ok"))
                .testsTotal(1)
                .testsPassed(1)
                .build();
    }

    @Test
    void javascriptRequestsLocalInstructorFilesWithoutUsingTheJavaOnlyFilter() {
        service = new EvaluationService(attemptRepository, new SandboxRequestMapper(new ToolchainRegistry(List.of(
                new JavaToolchainModule(), new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule()))),
                new AttemptReadAccessPolicy(teachingAccess), testFilesProvider, profileProvider, engineService,
                templateBindings, bugFixGrading, workspaceService, correctionWriter, transactions());
        givenTheAttempt();
        EvaluationProfile profile = EvaluationProfile.builder().id("javascript").version(1)
                .language(ProgrammingLanguage.JAVASCRIPT).build();
        when(profileProvider.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVASCRIPT)).thenReturn(profile);
        when(testFilesProvider.fetchLocalTestFiles("challenge-1", ProgrammingLanguage.JAVASCRIPT))
                .thenReturn(List.of(FileContent.builder().path("tests/hidden/index.spec.js").content("test").build()));
        when(engineService.evaluate(any(), any(), any(), any())).thenReturn(completedResult());
        service.evaluate(request(null, ProgrammingLanguage.JAVASCRIPT), STUDENT, true);
        verify(testFilesProvider).fetchLocalTestFiles("challenge-1", ProgrammingLanguage.JAVASCRIPT);
        verify(testFilesProvider, never()).fetchTestFiles(any());
    }
}
