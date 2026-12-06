package ar.edu.utn.frc.tup.p4.vpcr.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxRepository;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeAuthoringResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentInput;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionGradeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Verifies markReady publication rules against the real Spring/JPA stack. */
@SpringBootTest(properties = "app.toolchain.typescript.enabled=true")
@AutoConfigureMockMvc
@Transactional
class ReviewChallengeMarkReadyIntegrationTest {

    private static final String CHALLENGE_ID = "00000000-0000-0000-0000-000000000a01";
    private static final String TYPESCRIPT_CHALLENGE_ID = "00000000-0000-0000-0000-000000000a11";
    private static final String ATTEMPT_ID = "00000000-0000-0000-0000-000000000a02";
    private static final String COHORT_ID = "00000000-0000-0000-0000-000000000a03";
    private static final String STUDENT_UUID = "00000000-0000-0000-0000-000000000a04";
    /** A challenge owned by a teacher identified by a UUID, as the gateway sends. */
    private static final String UUID_CHALLENGE_ID = "00000000-0000-0000-0000-000000000a21";
    private static final String UUID_PROFESSOR = "00000000-0000-0000-0000-000000000a22";
    private static final String ORIGINAL = "one\ntwo\nthree\n";
    private static final String MODIFIED = "one\ntwo changed\nthree\n";
    private static final String FILE_PATH = "src/Main.java";
    private static final String TYPESCRIPT_FILE_PATH = "src/Main.ts";

    @Autowired
    private ReviewChallengeService reviewChallengeService;
    @Autowired
    private ReviewChallengeJpaRepository reviewChallengeRepository;
    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ReviewContentVersionJpaRepository versionRepository;

    @Autowired
    private ReviewSubmissionService reviewSubmissionService;

    @Autowired
    private ReviewSubmissionJpaRepository submissionRepository;

    @Autowired
    private ReviewSubmissionGradeJpaRepository gradeRepository;

    @Autowired
    private PlatformEventOutboxRepository eventOutboxRepository;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AttemptService attemptService;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private PracticalChallengeCatalog catalog;

    @Autowired
    private StubEngineChallengeJpaRepository engineRepository;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;

    @MockitoBean
    private PermissionSource permissions;

    @BeforeEach
    void prepareDraftChallenge() {
        when(teachingMembership.teachingMembershipOf(eq(COHORT_ID), eq("prof-1"))).thenReturn(
                Optional.of(new TeachingMembershipPort.TeachingMembership(COHORT_ID, "prof-1",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        ChallengeTypeEntity type = catalog.resolveType(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                ProgrammingLanguage.JAVA);
        UUID orgId = UUID.fromString("7e570000-0000-4000-8000-000000000001");
        challengeRepository.saveAndFlush(PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID).challengeId(CHALLENGE_ID).courseId("course-1")
                .courseCohortId(COHORT_ID).userCreatorId("prof-1").challengeType(type)
                .organizationId(orgId)
                .statement("Review the change").repositoryUrl("https://unused.example/review")
                .creationDatetime(Instant.now()).version(1).build());
        engineRepository.saveAndFlush(StubEngineChallengeEntity.builder()
                .id(CHALLENGE_ID).title("VPCR markReady").difficulty(Difficulty.MEDIUM).build());
    }

    @Test
    void markReadyPublishesAValidDraftWithReadyMetadataAndHash() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", validRequest());

        ReviewChallengeAuthoringResponse response = reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");

        assertThat(response.status()).isEqualTo("READY");
        ReviewChallengeEntity aggregate = reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow();
        assertThat(aggregate.getStatus()).isEqualTo("READY");
        assertThat(aggregate.getContentHash()).hasSize(64);
        ReviewContentVersionEntity version = currentVersion(aggregate);
        assertThat(version.getStatus()).isEqualTo("READY");
        assertThat(version.getReadyAt()).isNotNull();
        assertThat(version.getReadyBy()).isEqualTo("prof-1");
        assertThat(version.getContentHash()).isEqualTo(aggregate.getContentHash());
    }

    @Test
    void markReadyAssignsARandomNumberWhenTheTeacherLeftItEmpty() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", requestWithoutPullRequestDefaults());

        ReviewChallengeAuthoringResponse response = reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");

        assertThat(response.status()).isEqualTo("READY");
        ReviewContentVersionEntity version = currentVersion(
                reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow());
        assertThat(version.getPrNumber()).isBetween(1, 200);
    }

    @ParameterizedTest
    @CsvSource({"es,compañero", "en,classmate", "pt,colega"})
    void markReadyAssignsTheDefaultAuthorOfTheAuthoringLanguage(String language, String expectedAuthor) {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", requestWithoutPullRequestDefaults());

        reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", language);

        ReviewContentVersionEntity version = currentVersion(
                reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow());
        assertThat(version.getPrAuthor()).isEqualTo(expectedAuthor);
    }

    @Test
    void markReadyKeepsTheNumberAndAuthorTheTeacherProvided() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", validRequest());

        reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");

        ReviewContentVersionEntity version = currentVersion(
                reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow());
        assertThat(version.getPrNumber()).isEqualTo(1);
        assertThat(version.getPrAuthor()).isEqualTo("Author");
    }

    @Test
    void markReadyHashesThePublishedNumberAndAuthor() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", requestWithoutPullRequestDefaults());

        reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");

        ReviewContentVersionEntity version = currentVersion(
                reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow());
        assertThat(version.getContentHash())
                .as("the stored hash covers the published pull-request number and author")
                .isEqualTo(new ReviewContentHashSupport(objectMapper).contentHash(version));
    }

    @Test
    void readyEndpointAssignsTheDefaultsWhenTheTeacherLeavesThePullRequestEmpty() throws Exception {
        UUID professor = UUID.fromString(UUID_PROFESSOR);
        when(permissions.load(professor)).thenReturn(new PermissionSnapshot(professor,
                UUID.fromString("7e570000-0000-4000-8000-000000000001"), 1,
                Set.of("practical-challenge.challenge-authoring.write")));
        when(teachingMembership.teachingMembershipOf(eq(COHORT_ID), eq(UUID_PROFESSOR))).thenReturn(
                Optional.of(new TeachingMembershipPort.TeachingMembership(COHORT_ID, UUID_PROFESSOR,
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        ChallengeTypeEntity type = catalog.resolveType(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                ProgrammingLanguage.JAVA);
        challengeRepository.saveAndFlush(PracticalChallengeEntity.builder()
                .id(UUID_CHALLENGE_ID).challengeId(UUID_CHALLENGE_ID).courseId("course-1")
                .courseCohortId(COHORT_ID).userCreatorId(UUID_PROFESSOR).challengeType(type)
                .organizationId(UUID.fromString("7e570000-0000-4000-8000-000000000001"))
                .statement("Review the change").repositoryUrl("https://unused.example/review")
                .creationDatetime(Instant.now()).version(1).build());
        engineRepository.saveAndFlush(StubEngineChallengeEntity.builder()
                .id(UUID_CHALLENGE_ID).title("VPCR ready endpoint").difficulty(Difficulty.MEDIUM).build());
        reviewChallengeService.createChallenge(UUID_CHALLENGE_ID, UUID_PROFESSOR,
                requestWithoutPullRequestDefaults());

        mockMvc.perform(post("/api/practical-challenge/challenges/" + UUID_CHALLENGE_ID + "/review-content/ready")
                        .headers(professorIdentity(UUID_PROFESSOR))
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "pt-BR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.pull_request.author").value("colega"));

        ReviewContentVersionEntity version = currentVersion(
                reviewChallengeRepository.findByChallengeId(UUID_CHALLENGE_ID).orElseThrow());
        assertThat(version.getPrAuthor()).isEqualTo("colega");
        assertThat(version.getPrNumber()).isBetween(1, 200);
    }

    @Test
    void markReadyPublishesANonJavaDraft() {
        ChallengeTypeEntity type = catalog.resolveType(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                ProgrammingLanguage.TYPESCRIPT);
        UUID orgId = UUID.fromString("7e570000-0000-4000-8000-000000000001");
        challengeRepository.saveAndFlush(PracticalChallengeEntity.builder()
                .id(TYPESCRIPT_CHALLENGE_ID).challengeId(TYPESCRIPT_CHALLENGE_ID).courseId("course-1")
                .courseCohortId(COHORT_ID).userCreatorId("prof-1").challengeType(type)
                .organizationId(orgId)
                .statement("Review the TypeScript change").repositoryUrl("https://unused.example/review")
                .creationDatetime(Instant.now()).version(1).build());
        engineRepository.saveAndFlush(StubEngineChallengeEntity.builder()
                .id(TYPESCRIPT_CHALLENGE_ID).title("VPCR TypeScript markReady").difficulty(Difficulty.MEDIUM)
                .build());

        reviewChallengeService.createChallenge(TYPESCRIPT_CHALLENGE_ID, "prof-1", typeScriptRequest());
        ReviewChallengeAuthoringResponse response = reviewChallengeService.markReady(
                TYPESCRIPT_CHALLENGE_ID, "prof-1", "es");

        assertThat(response.status()).isEqualTo("READY");
        ReviewChallengeEntity aggregate = reviewChallengeRepository
                .findByChallengeId(TYPESCRIPT_CHALLENGE_ID).orElseThrow();
        ReviewContentVersionEntity version = currentVersion(aggregate);
        assertThat(version.getLanguage()).isEqualTo("TYPESCRIPT");
        assertThat(version.getStatus()).isEqualTo("READY");
    }

    @Test
    void markReadyRejectsADraftWithoutValidExpectedFindings() {
        ReviewChallengeRequest request = validRequest();
        request.setExpectedFindings(null);
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", request);

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es"));

        assertThat(exception.getErrorCode()).isEqualTo(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID);
        assertThat(exception.getProblems()).anyMatch(problem ->
                "expected_findings".equals(problem.field()));
        assertThat(reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow().getStatus())
                .isEqualTo("DRAFT");
    }

    @Test
    void markReadyRejectsIncompleteAuthoringMetadata() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", ReviewChallengeRequest.builder()
                .title("Review").statement("Find the issue").language("JAVA")
                .files(List.of(ReviewChallengeRequest.FileInput.builder().path(FILE_PATH)
                        .originalContent(ORIGINAL).modifiedContent(MODIFIED).build()))
                .build());

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es"));

        assertThat(exception.getErrorCode()).isEqualTo(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID);
        assertThat(reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow().getStatus())
                .isEqualTo("DRAFT");
    }

    @Test
    void markReadyTwiceKeepsASingleReadyVersion() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", validRequest());
        UUID contentId = reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow().getId();

        ReviewChallengeAuthoringResponse first = reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");
        ReviewChallengeAuthoringResponse second = reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");

        assertThat(second.status()).isEqualTo("READY");
        assertThat(second.contentHash()).isEqualTo(first.contentHash());
        assertThat(versionRepository.findByContentIdAndVersionNumber(contentId, 1)).isPresent();
        assertThat(versionRepository.findAll().stream()
                .filter(version -> contentId.equals(version.getContent().getId()))).hasSize(1);
    }

    @Test
    void editingAfterReadyLeavesTheAttemptPinnedToTheOriginalVersion() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", validRequest());
        reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");
        ReviewContentVersionEntity ready = currentVersion(
                reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow());

        attemptService.start(new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, "student-1",
                COHORT_ID, null), "student-1", false);
        AttemptEntity started = attemptRepository.findById(ATTEMPT_ID).orElseThrow();
        assertThat(started.getVpcrContentVersionId()).isEqualTo(ready.getId());

        createLaterDraft();

        assertThat(attemptRepository.findById(ATTEMPT_ID).orElseThrow().getVpcrContentVersionId())
                .as("an in-progress attempt keeps its pinned READY version after a later edit")
                .isEqualTo(ready.getId());
        assertThat(versionRepository.findById(ready.getId()).orElseThrow().getStatus())
                .isEqualTo("READY");
        ReviewChallengeEntity aggregate = reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow();
        assertThat(aggregate.getVersionNumber()).isEqualTo(2);
        assertThat(aggregate.getStatus()).isEqualTo("DRAFT");
    }

    @Test
    void startedAttemptInheritsChallengeOrganizationId() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", validRequest());
        reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");

        attemptService.start(new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, "student-1",
                COHORT_ID, null), "student-1", false);
        AttemptEntity started = attemptRepository.findById(ATTEMPT_ID).orElseThrow();

        assertThat(started.getOrganizationId())
            .as("the VPCR attempt must inherit the challenge's exact organization")
            .isEqualTo(challengeRepository.findById(CHALLENGE_ID).orElseThrow().getOrganizationId());
    }

    @Test
    void getReviewChallengeReturnsReadyContentPinnedToTheAttempt() throws Exception {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", validRequest());
        reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");
        ReviewContentVersionEntity ready = currentVersion(
                reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow());
        attemptService.start(new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_UUID,
                COHORT_ID, null), STUDENT_UUID, false);

        mockMvc.perform(get("/api/practical-challenge/attempts/{attempt_id}/review-challenge", ATTEMPT_ID)
                        .headers(studentIdentity()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_version_id").value(ready.getId().toString()))
                .andExpect(jsonPath("$.title").value("Review"))
                .andExpect(jsonPath("$.diff.files[0].path").value(FILE_PATH))
                .andExpect(jsonPath("$.diff.files[0].original_content").doesNotExist());
    }

    @Test
    void submitReviewPersistsTheRealPinnedVersionAfterAggregateMovesToNewDraft() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", validRequest());
        reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");
        ReviewContentVersionEntity ready = currentVersion(
                reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow());
        attemptService.start(new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, "student-1",
                COHORT_ID, null), "student-1", false);
        createLaterDraft();

        ReviewSubmissionOutcome outcome = reviewSubmissionService.submitReview(
                ReviewSubmissionRequest.builder().attemptId(ATTEMPT_ID).decision("COMMENT_ONLY")
                        .comments(List.of(ReviewCommentInput.builder().targetType("PR_MESSAGE")
                                .prPart("DESCRIPTION").severity("MINOR")
                                .body("Clarify the description").build()))
                        .build(), "student-1");

        assertThat(outcome.submission().getContentVersionId()).isEqualTo(ready.getId());
        assertThat(outcome.submission().getContentVersionNumber()).isEqualTo(ready.getVersionNumber());
        assertThat(outcome.submission().getContentSnapshot()).isEqualTo(ready.getDiff());
        assertThat(submissionRepository.findByAttemptIdWithComments(ATTEMPT_ID)).isPresent();
    }

    @Test
    void autoGradesARealSubmissionPersistsItAndReplaysWithItsComments() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", validRequest());
        reviewChallengeService.markReady(CHALLENGE_ID, "prof-1", "es");
        attemptService.start(new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, "student-1",
                COHORT_ID, null), "student-1", false);
        ReviewSubmissionRequest request = ReviewSubmissionRequest.builder()
                .attemptId(ATTEMPT_ID).decision("REQUEST_CHANGES")
                .comments(List.of(ReviewCommentInput.builder()
                        .targetType("FILE").filePath(FILE_PATH).startLine(1).endLine(2)
                        .side("NEW").severity("MAJOR").body("Guard the value").build()))
                .build();

        ReviewSubmissionOutcome first = reviewSubmissionService.submitReview(request, "student-1");

        assertThat(first.replay()).isFalse();
        assertThat(first.grade()).isNotNull();
        assertThat(first.grade().getQuality()).isEqualByComparingTo("100.00");
        assertThat(first.submission().getComments()).hasSize(1);
        var storedGrade = gradeRepository.findFirstByAttemptIdOrderByRevisionDesc(ATTEMPT_ID).orElseThrow();
        assertThat(storedGrade.getQuality()).isEqualByComparingTo("100.00");
        assertThat(attemptRepository.findById(ATTEMPT_ID).orElseThrow().getInlineQuality())
                .isEqualByComparingTo("100.00");
        assertThat(eventOutboxRepository.existsByMessageKeyAndEventBodyContaining(
                ATTEMPT_ID, "CHALLENGE_CORRECTED")).isTrue();
        long gradeCount = gradeRepository.count();
        long outboxCount = eventOutboxRepository.count();

        ReviewSubmissionOutcome replay = reviewSubmissionService.submitReview(request, "student-1");

        assertThat(replay.replay()).isTrue();
        assertThat(replay.grade().getQuality()).isEqualByComparingTo("100.00");
        assertThat(replay.submission().getComments()).hasSize(1);
        assertThat(gradeRepository.count()).isEqualTo(gradeCount);
        assertThat(eventOutboxRepository.count()).isEqualTo(outboxCount);
    }

    private ReviewContentVersionEntity currentVersion(ReviewChallengeEntity aggregate) {
        return versionRepository.findByContentIdAndVersionNumber(aggregate.getId(),
                aggregate.getVersionNumber()).orElseThrow();
    }

    private void createLaterDraft() {
        reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1", ReviewChallengeRequest.builder()
                .title("Review v2").statement("Review the newer change").language("JAVA")
                .lockVersion(reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow()
                        .getLockVersion())
                .pullRequest(ReviewChallengeRequest.PullRequest.builder().number(2).title("PR v2")
                        .description("Newer description").author("Author").state("OPEN")
                        .headBranch("feature-v2").baseBranch("main").build())
                .files(List.of(ReviewChallengeRequest.FileInput.builder().path(FILE_PATH)
                        .originalContent(ORIGINAL).modifiedContent("one\ntwo changed again\nthree\n")
                        .build()))
                .expectedFindings(findingsFor("one\ntwo changed again\nthree\n"))
                .build());
    }

    private HttpHeaders studentIdentity() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.USER_ID, STUDENT_UUID);
        headers.add(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.USER_ROLES, "STUDENT");
        headers.add(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.ORGANIZATION_ID,
                "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private HttpHeaders professorIdentity() {
        return professorIdentity("prof-1");
    }

    private HttpHeaders professorIdentity(String userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.USER_ID, userId);
        headers.add(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.add(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.ORGANIZATION_ID,
                "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private ReviewChallengeRequest validRequest() {
        return ReviewChallengeRequest.builder()
                .title("Review").statement("Review the submitted change").language("JAVA")
                .pullRequest(ReviewChallengeRequest.PullRequest.builder().number(1).title("PR")
                        .description("Description").author("Author").state("OPEN")
                        .headBranch("feature").baseBranch("main").build())
                .files(List.of(ReviewChallengeRequest.FileInput.builder().path(FILE_PATH)
                        .originalContent(ORIGINAL).modifiedContent(MODIFIED).build()))
                .expectedFindings(findingsFor(MODIFIED))
                .build();
    }

    private ReviewChallengeRequest requestWithoutPullRequestDefaults() {
        return ReviewChallengeRequest.builder()
                .title("Review").statement("Review the submitted change").language("JAVA")
                .pullRequest(ReviewChallengeRequest.PullRequest.builder().title("PR")
                        .description("Description").state("OPEN")
                        .headBranch("feature").baseBranch("main").build())
                .files(List.of(ReviewChallengeRequest.FileInput.builder().path(FILE_PATH)
                        .originalContent(ORIGINAL).modifiedContent(MODIFIED).build()))
                .expectedFindings(findingsFor(MODIFIED))
                .build();
    }

    private ReviewChallengeRequest typeScriptRequest() {
        return ReviewChallengeRequest.builder()
                .title("Review").statement("Review the submitted change").language("TYPESCRIPT")
                .pullRequest(ReviewChallengeRequest.PullRequest.builder().number(1).title("PR")
                        .description("Description").author("Author").state("OPEN")
                        .headBranch("feature").baseBranch("main").build())
                .files(List.of(ReviewChallengeRequest.FileInput.builder().path(TYPESCRIPT_FILE_PATH)
                        .originalContent(ORIGINAL).modifiedContent(MODIFIED).build()))
                .expectedFindings(findingsFor(MODIFIED, TYPESCRIPT_FILE_PATH))
                .build();
    }

    private List<ReviewChallengeRequest.ExpectedFindingInput> findingsFor(String modified) {
        return findingsFor(modified, FILE_PATH);
    }

    private List<ReviewChallengeRequest.ExpectedFindingInput> findingsFor(String modified, String path) {
        ReviewAnchorIdentitySupport identity = new ReviewAnchorIdentitySupport();
        List<FileDiff> files = new ReviewDiffService().diff(List.of(
                new ar.edu.utn.frc.tup.p4.vpcr.diff.DiffInput(path, ORIGINAL, modified)));
        String diffHash = identity.diffHash(files);
        String fingerprint = identity.fingerprint(files.getFirst(), "NEW", 1, 2);
        return List.of(ReviewChallengeRequest.ExpectedFindingInput.builder()
                .title("Missing null check").severity("MAJOR").filePath(path)
                .explanation("Guard the value")
                .anchors(List.of(ReviewChallengeRequest.ExpectedFindingAnchorInput.builder()
                        .side("NEW").startLine(1).endLine(2)
                        .diffHash(diffHash).fingerprint(fingerprint).build()))
                .build());
    }
}
