package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftSnapshot;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewRepository;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BugFixPreviewServiceTest {

    private static final String CHALLENGE_ID = "challenge-1";

    private static final String OWNER = "professor-1";
    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String COHORT = "cohort-1";
    private static final String CO_TEACHER = "professor-2";
    private static final String READ_ONLY = "professor-3";

    @Mock
    private BugFixPreviewRepository previews;

    @Mock
    private PracticalChallengeJpaRepository challenges;

    @Mock
    private ObjectProvider<BugFixPreviewRunner> runners;

    @Mock
    private ApplicationEventPublisher events;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private DraftGradingValidator grading;

    @Mock
    private TeachingMembershipPort membership;

    private BugFixPreviewService service;

    @BeforeEach
    void setUp() {
        service = new BugFixPreviewService(previews, challenges, runners, events, new ObjectMapper(),
                transactionManager, grading, new ChallengeAccessPolicy(new RequestTeachingMemberships(membership)));
    }

    @Test
    void requestsRecoveryBeforeExpiringPendingPreviews() {
        var preview = mock(BugFixPreviewEntity.class);
        UUID previewId = UUID.randomUUID();
        when(preview.getId()).thenReturn(previewId);
        when(preview.getSandboxExecutionId()).thenReturn("execution-1");
        when(previews.findAllByStatusAndSandboxExecutionIdIsNotNull(eq(BugFixPreviewStatus.PENDING), any()))
                .thenReturn(List.of(preview));

        service.sweepPreviews();

        var order = org.mockito.Mockito.inOrder(events, previews);
        order.verify(events).publishEvent(new BugFixPreviewRecoveryRequested(previewId.toString(), "execution-1"));
        order.verify(previews).findAllByStatusAndRequestedAtBefore(eq(BugFixPreviewStatus.PENDING), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"../Calc.java", "src/../../Calc.java", "src\\..\\..\\Calc.java", "/src/Calc.java",
            "C:/src/Calc.java", "tests/CalcTest.java", "src/tests/CalcTest.java", "Tests/CalcTest.java",
            "src/test/java/CalcTest.java", "module/src/test/java/CalcTest.java"})
    void refusesUnsafeOrTestPaths(String path) {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge()));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, List.of(new WorkspaceFile(path, "class C {}"))))
                .isInstanceOf(BugFixBaselineException.class)
                .extracting(failure -> ((BugFixBaselineException) failure).getCode())
                .isEqualTo(path.contains("..") || path.startsWith("/") || path.contains(":")
                        ? PracticalErrorCode.PRACTICAL_WORKSPACE_PATH_INVALID
                        : PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED);
        verify(previews, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"src/main/java/com/acme/tests/Main.java", "src/main/java/tests/Util.java",
            "src/main/java/com/acme/Contest.java"})
    void acceptsProductionPackagesNamedTests(String path) {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge()));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        BugFixPreviewView view = service.request(CHALLENGE_ID, OWNER, List.of(new WorkspaceFile(path, "class C {}")));

        assertThat(view.getStatus()).isEqualTo(BugFixPreviewStatus.PENDING);
    }

    @Test
    void retainsAnEditorSnapshotOfSourceFiles() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge()));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        BugFixPreviewView view = service.request(CHALLENGE_ID, OWNER,
                List.of(new WorkspaceFile("src/main/java/Calc.java", "class Calc {}")));

        assertThat(view.getStatus()).isEqualTo(BugFixPreviewStatus.PENDING);
        verify(events).publishEvent(new BugFixPreviewRequested(view.getPreviewId()));
    }

    @Test
    void expiresOneBatchOfStalePreviewsPerRun() {
        BugFixPreviewEntity stale = BugFixPreviewEntity.pending(BugFixPreviewRun.builder().challengeId(CHALLENGE_ID)
                .repositoryUrl("https://github.com/org/challenge-1").language(ProgrammingLanguage.JAVA)
                .testsCommitSha("b".repeat(40)).build(), "[]", Instant.now().minusSeconds(3600));
        when(previews.findAllByStatusAndRequestedAtBefore(eq(BugFixPreviewStatus.PENDING), any(),
                eq(PageRequest.of(0, 100)))).thenReturn(List.of(stale));

        service.failInterruptedPreviews();

        assertThat(stale.isPending()).isFalse();
        verify(previews).findAllByStatusAndRequestedAtBefore(eq(BugFixPreviewStatus.PENDING), any(), any());
    }

    private static final List<WorkspaceFile> DRAFT = List.of(
            new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
            new WorkspaceFile("src/test/java/ar/edu/utn/visible/MainVisibleTest.java", "class MainVisibleTest {}"),
            new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java", "class MainHiddenTest {}"),
            new WorkspaceFile("tests/grading.yml", """
                    schemaVersion: 1
                    profile: java21-junit
                    suites:
                      - id: hidden
                        name: Bug detection
                        points: 100
                        scoring: proportional
                        select:
                          classes: [ar.edu.utn.hidden.MainHiddenTest]
                    """));

    @Test
    void saveExecutionsAreFreshAndTaggedIndependentlyOfOptionalPreviews() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge(null)));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        BugFixPreviewView optional = service.request(CHALLENGE_ID, OWNER, DRAFT, PreviewTestSource.DRAFT, null);
        BugFixPreviewView saving = service.request(CHALLENGE_ID, OWNER, DRAFT, PreviewTestSource.DRAFT, "save-1");

        assertThat(saving.getPreviewId()).isNotEqualTo(optional.getPreviewId());
        var captor = org.mockito.ArgumentCaptor.forClass(BugFixPreviewEntity.class);
        verify(previews, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues().get(0).getSaveOperationId()).isNull();
        assertThat(captor.getAllValues().get(1).getSaveOperationId()).isEqualTo("save-1");
        assertThat(saving.getSnapshotDigest()).isEqualTo(DraftSnapshot.digestOf(DRAFT));
    }

    @Test
    void aSavePreviewRetainsItsExactRequestDigest() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge(null)));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        String digest = "a".repeat(64);

        service.request(CHALLENGE_ID, OWNER, DRAFT, PreviewTestSource.DRAFT, "save-1", digest);

        var captor = org.mockito.ArgumentCaptor.forClass(BugFixPreviewEntity.class);
        verify(previews).save(captor.capture());
        assertThat(captor.getValue().getSaveRequestDigest()).isEqualTo(digest);
    }

    @Test
    void previewsAFirstCompleteDraftWithoutSavedTests() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge(null)));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        BugFixPreviewView view = service.request(CHALLENGE_ID, OWNER, DRAFT, PreviewTestSource.DRAFT, null);

        assertThat(view.getStatus()).isEqualTo(BugFixPreviewStatus.PENDING);
        assertThat(view.getTestSource()).isEqualTo(PreviewTestSource.DRAFT);
        verify(grading).validate(DRAFT.get(3).content(), ORGANIZATION);
        assertThat(view.getSnapshotDigest()).isEqualTo(DraftSnapshot.digestOf(DRAFT)).hasSize(64);
        verify(events).publishEvent(new BugFixPreviewRequested(view.getPreviewId()));
        verify(challenges, never()).save(any());
    }

    @Test
    void saveValidationDoesNotInheritOptionalPreviewSizeLimits() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge(null)));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        List<WorkspaceFile> files = new java.util.ArrayList<>(DRAFT);
        for (int index = 0; index < 101; index++) {
            files.add(new WorkspaceFile("docs/file-" + index + ".md", "x".repeat(8192)));
        }

        assertThat(service.request(CHALLENGE_ID, OWNER, files, PreviewTestSource.DRAFT, "save-large")
                .getStatus()).isEqualTo(BugFixPreviewStatus.PENDING);
        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, files, PreviewTestSource.DRAFT, null))
                .isInstanceOf(BugFixBaselineException.class);
        verify(previews).save(any());
    }

    @Test
    void rejectsInvalidGradingWithoutSavingOrSchedulingAPreview() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge(null)));
        org.mockito.Mockito.doThrow(new BugFixBaselineException(org.springframework.http.HttpStatus.BAD_REQUEST,
                PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_GRADING_INVALID, "Invalid tests/grading.yml"))
                .when(grading).validate(DRAFT.get(3).content(), ORGANIZATION);

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, DRAFT, PreviewTestSource.DRAFT, null))
                .isInstanceOf(BugFixBaselineException.class).hasMessageContaining("grading.yml");
        verify(previews, never()).save(any());
        verify(challenges, never()).save(any());
        org.mockito.Mockito.verifyNoInteractions(events);
    }

    @Test
    void draftDigestChangesWhenAnyFileChanges() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge("b".repeat(40))));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        List<WorkspaceFile> edited = List.of(DRAFT.get(0), DRAFT.get(1), DRAFT.get(2),
                new WorkspaceFile("tests/grading.yml", DRAFT.get(3).content().replace("Bug detection", "Edited suite")));

        String first = service.request(CHALLENGE_ID, OWNER, DRAFT, PreviewTestSource.DRAFT, null).getSnapshotDigest();
        String second = service.request(CHALLENGE_ID, OWNER, edited, PreviewTestSource.DRAFT, null).getSnapshotDigest();

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void listsWhatAnIncompleteDraftLacks() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge("b".repeat(40))));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER,
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")),
                PreviewTestSource.DRAFT, null))
                .isInstanceOf(BugFixBaselineException.class)
                .hasMessageContaining("tests/grading.yml").hasMessageContaining("private test")
                .extracting(failure -> ((BugFixBaselineException) failure).getCode())
                .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE);
        verify(previews, never()).save(any());
    }

    @Test
    void refusesTestSourcesOutsideTheCanonicalTestTree() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge("b".repeat(40))));
        List<WorkspaceFile> files = new java.util.ArrayList<>(DRAFT);
        files.add(new WorkspaceFile("src/main/java/ar/edu/utn/StrayTest.java", "class StrayTest {}"));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, files, PreviewTestSource.DRAFT, null))
                .isInstanceOf(BugFixBaselineException.class).hasMessageContaining("StrayTest.java");
    }

    @ParameterizedTest
    @ValueSource(strings = {"../Calc.java", "tests/../../Calc.java", "/src/Calc.java", "C:/src/Calc.java"})
    void draftPreviewsStillRefuseUnsafePaths(String path) {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge("b".repeat(40))));
        List<WorkspaceFile> files = new java.util.ArrayList<>(DRAFT);
        files.add(new WorkspaceFile(path, "x"));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, files, PreviewTestSource.DRAFT, null))
                .isInstanceOf(BugFixBaselineException.class);
        verify(previews, never()).save(any());
    }

    @Test
    void strangersCannotSeeOrRunThePreviewsOfAChallengeWithoutCohort() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge("b".repeat(40))));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, "someone-else", DRAFT, PreviewTestSource.DRAFT, null))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.get(CHALLENGE_ID, UUID.randomUUID().toString(), "someone-else"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void aReadOnlyTeacherOfTheCohortReadsThePreviewsButIsForbiddenToRunThem() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(cohortChallenge()));
        when(membership.teachingMembershipOf(COHORT, READ_ONLY))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, READ_ONLY, TeachingRole.PROFESSOR_READ_ONLY)));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, READ_ONLY, DRAFT, PreviewTestSource.DRAFT, null))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> service.get(CHALLENGE_ID, UUID.randomUUID().toString(), READ_ONLY))
                .isInstanceOf(BugFixBaselineException.class)
                .extracting(failure -> ((BugFixBaselineException) failure).getCode())
                .isEqualTo(PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_FOUND);
    }

    @Test
    void aProfessorOfTheCohortMayRunPreviewsOfAnotherTeacher() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(cohortChallenge()));
        when(membership.teachingMembershipOf(COHORT, CO_TEACHER))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, CO_TEACHER, TeachingRole.PROFESSOR)));

        Throwable thrown = catchThrowable(() -> service.request(CHALLENGE_ID, CO_TEACHER, DRAFT,
                PreviewTestSource.DRAFT, null));
        assertThat(thrown).isNotInstanceOfAny(PracticalChallengeNotFoundException.class,
                PracticalChallengeEditForbiddenException.class);
    }

    private static PracticalChallengeEntity cohortChallenge() {
        LanguageEntity language = LanguageEntity.builder().id("java").name("JAVA").build();
        ProfileEntity profile = ProfileEntity.builder().id("java-io-v1").language(language).build();
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .userCreatorId(OWNER).courseCohortId(COHORT)
                .repositoryUrl("https://github.com/org/challenge-1").courseId("course-1")
                .versionCommitSha("a".repeat(40)).testsVersionCommitSha("b".repeat(40))
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-fixing-v1").profile(profile).build())
                .build();
    }

    @Test
    void savedPreviewsStillNeedSavedTests() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(bugFixingChallenge(null)));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER,
                List.of(new WorkspaceFile("src/main/java/Calc.java", "class Calc {}")), PreviewTestSource.SAVED, null))
                .isInstanceOf(BugFixBaselineException.class)
                .extracting(failure -> ((BugFixBaselineException) failure).getCode())
                .isEqualTo(PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY);
    }

    private static final String SPRING_COMPOSITION = "{\"composition_version\":2,\"catalog_version\":1,"
            + "\"components\":[{\"id\":\"api\",\"technology_id\":\"java\",\"runtime_ref\":\"java\","
            + "\"function\":\"BACKEND\",\"mode\":\"HTTP_SERVICE\",\"root\":\"components/api\","
            + "\"tasks\":[{\"id\":\"test\",\"kind\":\"TEST\"}],\"depends_on\":[],\"tests\":[],"
            + "\"stack_id\":\"spring-boot\"}]}";

    /** Dispatches a retained preview of a web challenge and returns the run its runner was handed. */
    private BugFixPreviewRun dispatchedRun(List<WorkspaceFile> files, WorkspaceService workspace) throws Exception {
        return dispatchedRun(files, workspace, null, null);
    }

    /**
     * Dispatches a retained preview. The preview row holds {@code storedTemplateSha} (null for a row written before
     * it was captured) and the challenge has moved to {@code currentTemplateSha} since the request (null: not moved).
     */
    private BugFixPreviewRun dispatchedRun(List<WorkspaceFile> files, WorkspaceService workspace,
            String storedTemplateSha, String currentTemplateSha) throws Exception {
        PracticalChallengeEntity challenge = bugFixingChallenge("b".repeat(40), "spring-boot");
        if (currentTemplateSha != null) {
            challenge.recordVersionCommitSha(currentTemplateSha);
        }
        UUID previewId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        BugFixPreviewEntity preview = mock(BugFixPreviewEntity.class);
        when(preview.isPending()).thenReturn(true);
        when(preview.getSourceFiles()).thenReturn(new ObjectMapper().writeValueAsString(files));
        when(preview.getChallengeId()).thenReturn(CHALLENGE_ID);
        when(preview.getLanguage()).thenReturn("JAVA");
        when(preview.getTestsCommitSha()).thenReturn("b".repeat(40));
        when(preview.getTemplateCommitSha()).thenReturn(storedTemplateSha);
        when(preview.getTestSource()).thenReturn(PreviewTestSource.SAVED);
        when(previews.findById(previewId)).thenReturn(Optional.of(preview));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        BugFixPreviewRunner runner = mock(BugFixPreviewRunner.class);
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(BugFixPreviewHandoff.ended(BaselineOutcome.failed("stop")));
        if (workspace != null) {
            @SuppressWarnings("unchecked")
            ObjectProvider<WorkspaceService> provider = mock(ObjectProvider.class);
            // Lenient: a console challenge never asks for the reader.
            org.mockito.Mockito.lenient().when(provider.getIfAvailable()).thenReturn(workspace);
            service.setWorkspace(provider);
        }

        service.dispatch(previewId.toString());

        var run = org.mockito.ArgumentCaptor.forClass(BugFixPreviewRun.class);
        verify(runner).start(run.capture());
        return run.getValue();
    }

    @Test
    void aWebChallengeCarriesTheCompositionOfTheSubmittedDraft() throws Exception {
        WorkspaceService workspace = mock(WorkspaceService.class);

        BugFixPreviewRun run = dispatchedRun(List.of(
                new WorkspaceFile(".tpi/composition.json", SPRING_COMPOSITION),
                new WorkspaceFile("components/api/src/main/java/App.java", "class App {}")), workspace);

        assertThat(run.getChallengeStackId()).isEqualTo("spring-boot");
        assertThat(run.getComposition().components()).extracting(component -> component.stackId())
                .containsExactly("spring-boot");
        assertThat(run.getTemplateCommitSha()).isEqualTo("a".repeat(40));
        verify(workspace, never()).readInlineTemplate(any(), any(), any());
    }

    @Test
    void aWebChallengeWithoutACompositionInTheDraftReadsItFromTheSavedCommits() throws Exception {
        WorkspaceService workspace = mock(WorkspaceService.class);
        when(workspace.readInlineTemplate(CHALLENGE_ID, "a".repeat(40), "b".repeat(40)))
                .thenReturn(new InlineTemplateSnapshot("a".repeat(40), "b".repeat(40),
                        List.of(new WorkspaceFile(".tpi/composition.json", SPRING_COMPOSITION)), List.of(), null));

        BugFixPreviewRun run = dispatchedRun(
                List.of(new WorkspaceFile("components/api/src/main/java/App.java", "class App {}")), workspace);

        assertThat(run.getComposition().components()).extracting(component -> component.stackId())
                .containsExactly("spring-boot");
    }

    @Test
    void theCompositionIsReadAtTheTemplateCommitOfTheRequestEvenIfASaveMovedTheChallengeSince() throws Exception {
        WorkspaceService workspace = mock(WorkspaceService.class);
        when(workspace.readInlineTemplate(CHALLENGE_ID, "a".repeat(40), "b".repeat(40)))
                .thenReturn(new InlineTemplateSnapshot("a".repeat(40), "b".repeat(40),
                        List.of(new WorkspaceFile(".tpi/composition.json", SPRING_COMPOSITION)), List.of(), null));

        BugFixPreviewRun run = dispatchedRun(
                List.of(new WorkspaceFile("components/api/src/main/java/App.java", "class App {}")), workspace,
                "a".repeat(40), "c".repeat(40));

        assertThat(run.getTemplateCommitSha()).isEqualTo("a".repeat(40));
        assertThat(run.getComposition().components()).extracting(component -> component.stackId())
                .containsExactly("spring-boot");
        verify(workspace, never()).readInlineTemplate(CHALLENGE_ID, "c".repeat(40), "b".repeat(40));
    }

    @Test
    void aPreviewStoredBeforeTheTemplateCommitWasCapturedStillReadsTheCommitOfTheChallenge() throws Exception {
        WorkspaceService workspace = mock(WorkspaceService.class);
        when(workspace.readInlineTemplate(CHALLENGE_ID, "c".repeat(40), "b".repeat(40)))
                .thenReturn(new InlineTemplateSnapshot("c".repeat(40), "b".repeat(40),
                        List.of(new WorkspaceFile(".tpi/composition.json", SPRING_COMPOSITION)), List.of(), null));

        BugFixPreviewRun run = dispatchedRun(
                List.of(new WorkspaceFile("components/api/src/main/java/App.java", "class App {}")), workspace,
                null, "c".repeat(40));

        assertThat(run.getTemplateCommitSha()).isEqualTo("c".repeat(40));
        assertThat(run.getComposition()).isNotNull();
    }

    @Test
    void aConsoleChallengeReadsTheSavedCompositionBecauseItMayGradeAFrontend() throws Exception {
        WorkspaceService workspace = mock(WorkspaceService.class);

        BugFixPreviewRun run = dispatchedRun(
                List.of(new WorkspaceFile("src/main/java/Calc.java", "class Calc {}")), workspace);

        assertThat(run.getComposition()).isNull();
        verify(workspace).readInlineTemplate(any(), any(), any());
    }

    @Test
    void aWebChallengeStillReadsTheCompositionWhenTheContractSaysItIsOne() throws Exception {
        WorkspaceService workspace = mock(WorkspaceService.class);
        when(workspace.readInlineTemplate(CHALLENGE_ID, "a".repeat(40), "b".repeat(40)))
                .thenReturn(new InlineTemplateSnapshot("a".repeat(40), "b".repeat(40),
                        List.of(new WorkspaceFile(".tpi/composition.json", SPRING_COMPOSITION)), List.of(), null));

        BugFixPreviewRun run = dispatchedRun(
                List.of(new WorkspaceFile("components/api/src/main/java/App.java", "class App {}")), workspace);

        assertThat(run.getComposition()).isNotNull();
    }

    @Test
    void requestingAPreviewStoresTheTemplateCommitTheChallengeHadThen() {
        PracticalChallengeEntity challenge = bugFixingChallenge("b".repeat(40));
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.request(CHALLENGE_ID, OWNER, List.of(new WorkspaceFile("src/main/java/Calc.java", "class Calc {}")));
        challenge.recordVersionCommitSha("c".repeat(40));

        var saved = org.mockito.ArgumentCaptor.forClass(BugFixPreviewEntity.class);
        verify(previews).save(saved.capture());
        assertThat(saved.getValue().getTemplateCommitSha()).isEqualTo("a".repeat(40));
    }

    @Test
    void aWebChallengeWhoseCompositionCannotBeReadTravelsWithoutOne() throws Exception {
        BugFixPreviewRun unreadable = dispatchedRun(List.of(
                new WorkspaceFile(".tpi/composition.json", "{"),
                new WorkspaceFile("components/api/src/main/java/App.java", "class App {}")), null);

        assertThat(unreadable.getChallengeStackId()).isEqualTo("spring-boot");
        assertThat(unreadable.getComposition()).isNull();
    }

    private static PracticalChallengeEntity bugFixingChallenge() {
        return bugFixingChallenge("b".repeat(40));
    }

    private static PracticalChallengeEntity bugFixingChallenge(String testsSha) {
        return bugFixingChallenge(testsSha, null);
    }

    private static PracticalChallengeEntity challengeIn(String languageName) {
        LanguageEntity language = LanguageEntity.builder().id(languageName.toLowerCase()).name(languageName).build();
        ProfileEntity profile = ProfileEntity.builder().id("profile-" + languageName).language(language).build();
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .userCreatorId(OWNER).repositoryUrl("https://github.com/org/challenge-1").courseId("course-1")
                .versionCommitSha("a".repeat(40)).testsVersionCommitSha("b".repeat(40))
                .challengeType(ChallengeTypeEntity.builder().id(languageName.toLowerCase() + "-bug-fixing-v1")
                        .profile(profile).build()).build();
    }

    private static final List<WorkspaceFile> TYPESCRIPT_DRAFT = List.of(
            new WorkspaceFile("src/index.ts", "export const a = 1;"),
            new WorkspaceFile("visible/index.test.ts", "it('a', () => {});"),
            new WorkspaceFile("tests/hidden/index.test.ts", "it('b', () => {});"),
            new WorkspaceFile("tests/grading.yml", "profile: node22-vitest"));

    @Test
    void retainsATypeScriptDraftWithTheTestsOfItsLayout() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challengeIn("TYPESCRIPT")));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        BugFixPreviewView view = service.request(CHALLENGE_ID, OWNER, TYPESCRIPT_DRAFT, PreviewTestSource.DRAFT, null);

        assertThat(view.getStatus()).isEqualTo(BugFixPreviewStatus.PENDING);
        verify(grading).validate("profile: node22-vitest", ORGANIZATION);
    }

    @Test
    void aTypeScriptChallengeRefusesJavaSourcesInItsDraft() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challengeIn("TYPESCRIPT")));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, DRAFT, PreviewTestSource.DRAFT, null))
                .isInstanceOf(BugFixBaselineException.class).hasMessageContaining("TypeScript");
        verify(previews, never()).save(any());
    }

    @Test
    void aLanguageWithoutALayoutIsRefusedAsUnsupported() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challengeIn("SQL")));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, TYPESCRIPT_DRAFT, PreviewTestSource.DRAFT, null))
                .isInstanceOf(BugFixBaselineException.class)
                .extracting(failure -> ((BugFixBaselineException) failure).getCode())
                .isEqualTo(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_LANGUAGE_UNSUPPORTED);
        verify(previews, never()).save(any());
    }

    private static final List<WorkspaceFile> CSHARP_DRAFT = List.of(
            new WorkspaceFile("src/Exercise/Solution.cs", "public static class Solution {}"),
            new WorkspaceFile("src/Exercise/Exercise.csproj", "<Project/>"),
            new WorkspaceFile("visible/AdditionTests.cs", "namespace Exercise.Visible; public class AdditionTests {}"),
            new WorkspaceFile("tests/hidden/AdditionTests.cs",
                    "namespace Exercise.Hidden; public class AdditionTests {}"),
            new WorkspaceFile("tests/grading.yml", "profile: dotnet10-mstest"));

    @Test
    void retainsACSharpDraftWithTheTestsOfItsLayout() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challengeIn("CSHARP")));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        BugFixPreviewView view = service.request(CHALLENGE_ID, OWNER, CSHARP_DRAFT, PreviewTestSource.DRAFT, null);

        assertThat(view.getStatus()).isEqualTo(BugFixPreviewStatus.PENDING);
        verify(grading).validate("profile: dotnet10-mstest", ORGANIZATION);
    }

    @Test
    void aCSharpChallengeRefusesJavaSourcesInItsDraft() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challengeIn("CSHARP")));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, DRAFT, PreviewTestSource.DRAFT, null))
                .isInstanceOf(BugFixBaselineException.class).hasMessageContaining("C#");
        verify(previews, never()).save(any());
    }

    @Test
    void aCSharpDraftWithParameterizedCasesIsRefusedBeforeAnythingRuns() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challengeIn("CSHARP")));
        List<WorkspaceFile> parameterized = List.of(
                new WorkspaceFile("src/Exercise/Solution.cs", "public static class Solution {}"),
                new WorkspaceFile("tests/hidden/AdditionTests.cs",
                        "namespace Exercise.Hidden; public class AdditionTests { [DataRow(1)] public void A(int x) {} }"),
                new WorkspaceFile("tests/grading.yml", "profile: dotnet10-mstest"));

        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, parameterized, PreviewTestSource.DRAFT, null))
                .isInstanceOf(BugFixBaselineException.class)
                .hasMessageContaining("parameterized MSTest cases are not supported");
        verify(previews, never()).save(any());
    }

    private static PracticalChallengeEntity bugFixingChallenge(String testsSha, String stackId) {
        LanguageEntity language = LanguageEntity.builder().id("java").name("JAVA").build();
        ProfileEntity profile = ProfileEntity.builder().id("java-io-v1").language(language).build();
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .userCreatorId(OWNER).stackId(stackId)
                .repositoryUrl("https://github.com/org/challenge-1").courseId("course-1")
                .versionCommitSha("a".repeat(40)).testsVersionCommitSha(testsSha)
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-fixing-v1").profile(profile).build())
                .build();
    }
}
