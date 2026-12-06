package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeAuthoringResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengePreviewResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewContentStatusResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ReviewChallengeServiceTest {
    private final ReviewChallengeJpaRepository repository = mock(ReviewChallengeJpaRepository.class);
    private final PracticalChallengeJpaRepository challengeRepository = mock(PracticalChallengeJpaRepository.class);
    private final ReviewContentVersionJpaRepository versionRepository = mock(ReviewContentVersionJpaRepository.class);
    private final TeachingCourseAccessPolicy teachingAccess = mock(TeachingCourseAccessPolicy.class);
    private final ReviewChallengeService service = new ReviewChallengeService(repository,
            new ObjectMapper(), challengeRepository, versionRepository, teachingAccess, null);
    private final ReviewChallengePreviewService previewService = new ReviewChallengePreviewService(new ObjectMapper());

    @Test
    void rejectsAbsoluteAndWindowsPathsBeforeGeneratingDiff() {
        for (String path : new String[]{"/absolute.txt", "C:/absolute.txt", "src\\Main.java", "src/../Main.java"}) {
            ReviewChallengeRequest request = requestWithPath(path);
            assertThrows(VpcrValidationException.class, () -> createDraft(request));
        }
        verifyNoInteractions(repository);
    }

    @Test
    void createsDeterministicSnapshotForValidContent() {
        when(repository.save(any(ReviewChallengeEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        ReviewChallengeEntity saved = createDraft(requestWithPath("src/Main.java"));
        assertEquals("challenge-1", saved.getChallengeId());
        assertEquals("DRAFT", saved.getStatus());
        org.junit.jupiter.api.Assertions.assertNotNull(saved.getDiff());
    }

    @Test
    void rejectsAStaleLockVersionBeforeOverwritingAnExistingDraft() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        ReviewChallengeEntity current = ReviewChallengeEntity.builder().id(UUID.randomUUID())
                .challengeId("challenge-1").title("Current").description("Statement")
                .diff("[]").versionNumber(1).status("DRAFT").lockVersion(4L).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(repository.findByChallengeId("challenge-1")).thenReturn(Optional.of(current));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(true);
        when(teachingAccess.isActiveWriterOf("prof-1", "cohort-1")).thenReturn(true);

        ReviewChallengeRequest request = requestWithPath("src/Main.java");
        request.setLockVersion(3L);
        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.createChallenge("challenge-1", "prof-1", request));

        assertEquals(PracticalErrorCode.CONFLICT, exception.getErrorCode());
        verify(repository, never()).save(any(ReviewChallengeEntity.class));
    }

    @Test
    void rejectsAnUpdateWithoutALockVersion() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        ReviewChallengeEntity current = ReviewChallengeEntity.builder().id(UUID.randomUUID())
                .challengeId("challenge-1").versionNumber(1).status("DRAFT").lockVersion(4L).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(repository.findByChallengeId("challenge-1")).thenReturn(Optional.of(current));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(true);
        when(teachingAccess.isActiveWriterOf("prof-1", "cohort-1")).thenReturn(true);

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.createChallenge("challenge-1", "prof-1", requestWithPath("src/Main.java")));

        assertEquals(PracticalErrorCode.CONFLICT, exception.getErrorCode());
        verify(repository, never()).save(any(ReviewChallengeEntity.class));
    }

    @Test
    void secureAuthoringRequiresChallengeOwner() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").challengeType(vpcrType()).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        assertThrows(ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException.class,
                () -> service.createChallenge("challenge-1", "prof-2", requestWithPath("src/Main.java")));
        verifyNoInteractions(repository);
    }

    @Test
    void secureAuthoringRejectsUnknownChallenge() {
        when(challengeRepository.findById("missing")).thenReturn(Optional.empty());
        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.createChallenge("missing", "prof-1", requestWithPath("src/Main.java")));
    }

    @Test
    void secureAuthoringRejectsAProfessorOutsideTheChallengeCourse() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(false);

        assertThrows(ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException.class,
                () -> service.createChallenge("challenge-1", "prof-1", requestWithPath("src/Main.java")));
        verifyNoInteractions(repository);
    }

    @Test
    void readOnlyCreatorCannotWriteContent() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(true);
        when(teachingAccess.isActiveWriterOf("prof-1", "cohort-1")).thenReturn(false);

        assertThrows(ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException.class,
                () -> service.createChallenge("challenge-1", "prof-1", requestWithPath("src/Main.java")));
        verifyNoInteractions(repository);
    }

    @Test
    void secureAuthoringRejectsAChallengeThatIsNotVpcr() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-hunting-v1").build()).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.createChallenge("challenge-1", "prof-1", requestWithPath("src/Main.java")));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID, exception.getErrorCode());
        assertEquals("challenge_type", exception.getProblems().getFirst().field());
        verifyNoInteractions(repository);
    }

    @Test
    void secureAuthoringRejectsAChallengeWithoutType() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.createChallenge("challenge-1", "prof-1", requestWithPath("src/Main.java")));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID, exception.getErrorCode());
        assertEquals("challenge_type", exception.getProblems().getFirst().field());
        verifyNoInteractions(repository);
    }

    @Test
    void readOnlyTeacherCanReadContentFromTheirCourseWithoutBeingTheCreator() {
        UUID contentId = UUID.randomUUID();
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        ReviewChallengeEntity content = ReviewChallengeEntity.builder().id(contentId)
                .challengeId("challenge-1").title("Review").description("Statement")
                .diff("{}").versionNumber(1).status("DRAFT").build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(repository.findByChallengeId("challenge-1")).thenReturn(Optional.of(content));
        when(teachingAccess.isActiveTeacherOf("reader-1", "cohort-1")).thenReturn(true);
        when(versionRepository.findByContentIdAndVersionNumber(contentId, 1))
                .thenReturn(Optional.of(version(1, "DRAFT")));

        Optional<ReviewChallengeAuthoringResponse> result = service.findAuthoringByChallengeId(
                "challenge-1", "reader-1", null);

        assertEquals(1, result.orElseThrow().versionNumber());
    }

    @Test
    void contentStatusAllowsTeacherOfChallengeCourse() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        ReviewChallengeEntity content = ReviewChallengeEntity.builder().id(UUID.randomUUID())
                .challengeId("challenge-1").title("Review").description("Statement")
                .diff("{}").versionNumber(3).status("READY").build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(repository.findByChallengeId("challenge-1")).thenReturn(Optional.of(content));
        when(teachingAccess.isActiveTeacherOf("reader-1", "cohort-1")).thenReturn(true);

        ReviewContentStatusResponse response = service.contentStatus("challenge-1", "reader-1");

        assertTrue(response.contentReady());
        assertEquals(3, response.versionNumber());
    }

    @Test
    void contentStatusRejectsTeacherOutsideChallengeCourse() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(teachingAccess.isActiveTeacherOf("reader-2", "cohort-1")).thenReturn(false);

        assertThrows(ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException.class,
                () -> service.contentStatus("challenge-1", "reader-2"));
        verifyNoInteractions(repository);
    }

    @Test
    void contentStatusReturnsNotFoundWhenAuthorizedChallengeHasNoContent() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(teachingAccess.isActiveTeacherOf("reader-1", "cohort-1")).thenReturn(true);
        when(repository.findByChallengeId("challenge-1")).thenReturn(Optional.empty());

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.contentStatus("challenge-1", "reader-1"));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND, exception.getErrorCode());
    }

    @Test
    void authoringPreviewDoesNotPersistContent() {
        ReviewChallengePreviewResponse preview = previewService.previewAuthoring(
                ReviewChallengeRequest.builder().title("Review").statement("Find the issue")
                        .language("JAVA")
                        .pullRequest(ReviewChallengeRequest.PullRequest.builder()
                                .number(1).title("PR").description("Description").author("Author")
                                .state("OPEN").headBranch("feature").baseBranch("main").build())
                        .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder()
                                .path("src/Main.java").originalContent("old").modifiedContent("new").build()))
                        .build());

        assertEquals(1, preview.files().size());
        verifyNoInteractions(repository);
    }

    @Test
    void authoringPreviewExposesWarningsAsContractStrings() {
        ReviewChallengePreviewResponse preview = previewService.previewAuthoring(
                ReviewChallengeRequest.builder().title("Review").statement("Find the issue")
                        .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder()
                                .path("src/Main.java").originalContent("same")
                                .modifiedContent("same").build()))
                        .build());

        assertEquals(java.util.List.of("file has no changes"), preview.warnings());
        assertTrue(preview.warnings().stream().allMatch(String.class::isInstance));
    }

    @Test
    void savesAnIncompleteDraftWithoutCompleteAuthoringMetadata() {
        when(repository.save(any(ReviewChallengeEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        ReviewChallengeRequest request = ReviewChallengeRequest.builder()
                .statement("Draft statement")
                .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder()
                        .path("src/Main.java").originalContent("old").modifiedContent("new").build()))
                .build();

        ReviewChallengeEntity saved = createDraft(request);

        assertEquals("", saved.getTitle());
        assertEquals("DRAFT", saved.getStatus());
    }

    @Test
    void authoringRejectsALanguageThatDoesNotMatchTheChallenge() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(true);
        when(teachingAccess.isActiveWriterOf("prof-1", "cohort-1")).thenReturn(true);
        ReviewChallengeRequest request = requestWithPath("src/Main.js");
        request.setLanguage("JAVASCRIPT");

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.createChallenge("challenge-1", "prof-1", request));

        assertEquals("language", exception.getProblems().getFirst().field());
        verify(repository, never()).save(any(ReviewChallengeEntity.class));
    }

    @Test
    void previewAuthorizationRejectsALanguageThatDoesNotMatchTheChallenge() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(true);
        when(teachingAccess.isActiveWriterOf("prof-1", "cohort-1")).thenReturn(true);
        ReviewChallengeRequest content = requestWithPath("src/Main.js");
        content.setLanguage("JAVASCRIPT");

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.authorizeAuthoringContent("challenge-1", "prof-1", content));

        assertEquals("language", exception.getProblems().getFirst().field());
    }

    @Test
    void previewServiceRejectsALanguageThatDoesNotMatchTheChallenge() {
        previewService.setAuthoringService(service);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(true);
        when(teachingAccess.isActiveWriterOf("prof-1", "cohort-1")).thenReturn(true);
        ReviewChallengeRequest content = requestWithPath("src/Main.js");
        content.setLanguage("JAVASCRIPT");

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> previewService.previewAuthoring("challenge-1", "prof-1", content));

        assertEquals("language", exception.getProblems().getFirst().field());
    }

    @Test
    void rejectsAuthoringWhenTheDeploymentDisablesTheChallengeLanguage() {
        ChallengeLanguagePolicy policy = mock(ChallengeLanguagePolicy.class);
        doThrow(new UnsupportedLanguageException("JAVASCRIPT", java.util.List.of("JAVA"),
                "JavaScript is disabled in this deployment"))
                .when(policy).requireCreatable(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                        ProgrammingLanguage.JAVASCRIPT);
        ReviewChallengeService guarded = new ReviewChallengeService(repository, new ObjectMapper(),
                challengeRepository, versionRepository, teachingAccess, policy);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1")
                .challengeType(vpcrType(ProgrammingLanguage.JAVASCRIPT)).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(true);
        when(teachingAccess.isActiveWriterOf("prof-1", "cohort-1")).thenReturn(true);
        ReviewChallengeRequest request = requestWithPath("src/Main.js");
        request.setLanguage("JAVASCRIPT");

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> guarded.createChallenge("challenge-1", "prof-1", request));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID, exception.getErrorCode());
        assertEquals("language", exception.getProblems().getFirst().field());
        assertTrue(exception.getProblems().getFirst().message().contains("disabled"));
        verify(repository, never()).save(any(ReviewChallengeEntity.class));
    }

    @Test
    void usesTheChallengeLanguageWhenTheDraftOmitsIt() {
        when(repository.save(any(ReviewChallengeEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1")
                .challengeType(vpcrType(ProgrammingLanguage.CSHARP)).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(true);
        when(teachingAccess.isActiveWriterOf("prof-1", "cohort-1")).thenReturn(true);
        ReviewChallengeRequest request = ReviewChallengeRequest.builder().statement("Draft")
                .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder().path("src/Main.cs")
                        .originalContent("old").modifiedContent("new").build()))
                .build();

        ReviewChallengeEntity saved = service.createChallenge("challenge-1", "prof-1", request);

        assertEquals("CSHARP", request.getLanguage());
        assertEquals("DRAFT", saved.getStatus());
    }

    @Test
    void rejectsInvalidDraftEvenWhenCompletenessIsNotRequired() {
        ReviewChallengeRequest request = ReviewChallengeRequest.builder()
                .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder()
                        .path("../unsafe.java").originalContent("old").modifiedContent("new").build()))
                .build();

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> createDraft(request));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID, exception.getErrorCode());
        assertEquals("files[0].path", exception.getProblems().get(0).field());
    }

    @Test
    void returnsCurrentAuthoringVersionWhenNoVersionIsRequested() {
        UUID contentId = UUID.randomUUID();
        stubOwnedContent(contentId);
        when(versionRepository.findByContentIdAndVersionNumber(contentId, 1))
                .thenReturn(Optional.of(version(1, "DRAFT")));

        Optional<ReviewChallengeAuthoringResponse> result = service.findAuthoringByChallengeId(
                "challenge-1", "prof-1", null);

        assertEquals(1, result.orElseThrow().versionNumber());
        assertEquals("DRAFT", result.orElseThrow().status());
        assertFalse(result.orElseThrow().problems().isEmpty());
    }

    @Test
    void authoringResponseIncludesPersistedVersionProblemsAndWarnings() {
        UUID contentId = UUID.randomUUID();
        stubOwnedContent(contentId);
        ReviewContentVersionEntity persistedVersion = version(1, "DRAFT");
        persistedVersion.setFiles(new java.util.ArrayList<>(java.util.List.of(
                ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentFileEntity.builder()
                        .path("src/Changed.java").position(0).originalContent("old")
                        .modifiedContent("new").build(),
                ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentFileEntity.builder()
                        .path("src/Unchanged.java").position(1).originalContent("same")
                        .modifiedContent("same").build())));
        when(versionRepository.findByContentIdAndVersionNumber(contentId, 1))
                .thenReturn(Optional.of(persistedVersion));

        ReviewChallengeAuthoringResponse response = service.findAuthoringByChallengeId(
                "challenge-1", "prof-1", null).orElseThrow();

        assertTrue(response.problems().isEmpty());
        assertEquals("file has no changes", response.warnings().getFirst().message());
    }

    @Test
    void returnsRequestedAuthoringVersionWhenItExists() {
        UUID contentId = UUID.randomUUID();
        stubOwnedContent(contentId);
        when(versionRepository.findByContentIdAndVersionNumber(contentId, 2))
                .thenReturn(Optional.of(version(2, "DRAFT")));

        Optional<ReviewChallengeAuthoringResponse> result = service.findAuthoringByChallengeId(
                "challenge-1", "prof-1", 2);

        assertEquals(2, result.orElseThrow().versionNumber());
    }

    @Test
    void rejectsAnExplicitlyMissingAuthoringVersion() {
        UUID contentId = UUID.randomUUID();
        stubOwnedContent(contentId);
        when(versionRepository.findByContentIdAndVersionNumber(contentId, 9)).thenReturn(Optional.empty());

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.findAuthoringByChallengeId("challenge-1", "prof-1", 9));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND, exception.getErrorCode());
    }

    @Test
    void fallsBackToAggregateWhenNoVersionHasBeenPersisted() {
        UUID contentId = UUID.randomUUID();
        stubOwnedContent(contentId);
        when(versionRepository.findByContentIdAndVersionNumber(contentId, 1)).thenReturn(Optional.empty());

        Optional<ReviewChallengeAuthoringResponse> result = service.findAuthoringByChallengeId(
                "challenge-1", "prof-1", null);

        assertEquals(1, result.orElseThrow().versionNumber());
        assertEquals("DRAFT", result.orElseThrow().status());
    }

    private ChallengeTypeEntity vpcrType() {
        return vpcrType(ProgrammingLanguage.JAVA);
    }

    private ChallengeTypeEntity vpcrType(ProgrammingLanguage language) {
        return ChallengeTypeEntity.builder().id("java-virtual-code-review-v1")
                .profile(ProfileEntity.builder().id("profile-1").name("profile")
                        .language(LanguageEntity.builder().id("language-1").name(language.name()).build())
                        .version(1).build())
                .version(1).build();
    }

    private ReviewChallengeEntity createDraft(ReviewChallengeRequest request) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(true);
        when(teachingAccess.isActiveWriterOf("prof-1", "cohort-1")).thenReturn(true);
        return service.createChallenge("challenge-1", "prof-1", request);
    }

    private void stubOwnedContent(UUID contentId) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .userCreatorId("prof-1").courseCohortId("cohort-1").challengeType(vpcrType()).build();
        ReviewChallengeEntity content = ReviewChallengeEntity.builder().id(contentId)
                .challengeId("challenge-1").title("Review").description("Statement")
                .diff("{}").versionNumber(1).status("DRAFT").build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(repository.findByChallengeId("challenge-1")).thenReturn(Optional.of(content));
        when(teachingAccess.isActiveTeacherOf("prof-1", "cohort-1")).thenReturn(true);
    }

    private ReviewContentVersionEntity version(int number, String status) {
        return ReviewContentVersionEntity.builder().versionNumber(number).status(status)
                .title("Review").statement("Statement").language("JAVA")
                .prNumber(1).prTitle("PR").prDescription("Description").prAuthor("Author")
                .prState("OPEN").prHeadBranch("feature").prBaseBranch("main")
                .files(new java.util.ArrayList<>()).build();
    }

    private ReviewChallengeRequest requestWithPath(String path) {
        return ReviewChallengeRequest.builder().title("Review").statement("Review this change")
                .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder().path(path)
                        .originalContent("one\ntwo\nthree\n")
                        .modifiedContent("one\ntwo changed\nthree\n").build())).build();
    }
}
