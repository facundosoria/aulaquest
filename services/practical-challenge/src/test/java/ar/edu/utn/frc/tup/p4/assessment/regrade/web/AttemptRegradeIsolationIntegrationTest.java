package ar.edu.utn.frc.tup.p4.assessment.regrade.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeRunner;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.AttemptRegradeRepository;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionSource;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxRepository;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.services.EngineProfileSeeder;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceSolutionSnapshotProvider;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CA4 of the teacher re-correction: running it changes nothing of the graded attempt. The correction
 * rows of {@code engine_corrections} stay identical, the student's {@code GET /correction} answers the
 * same bytes, and nothing reaches the Motor or the platform outbox. The copy runs through a test runner
 * that returns a finished result, so the only thing under test is the isolation.
 */
@SpringBootTest(properties = "eureka.client.enabled=false")
@AutoConfigureMockMvc
@Transactional
@Sql(scripts = "/ar/edu/utn/frc/tup/p4/assessment/regrade/review-tables.sql")
class AttemptRegradeIsolationIntegrationTest {

    private static final String STUDENT = "10000000-0000-4000-8000-000000000002";
    private static final String PROFESSOR = "10000000-0000-4000-8000-000000000001";
    private static final String SHA = "f".repeat(40);
    private static final String MAIN = "src/Main.java";
    private static final Instant BASE_TIME = Instant.parse("2026-10-21T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private EngineProfileSeeder seeder;
    @Autowired
    private EvaluationProfileJpaRepository evaluationProfileRepository;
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
    private EngineCorrectionJpaRepository correctionRepository;
    @Autowired
    private CorrectionDimensionJpaRepository dimensionRepository;
    @Autowired
    private PlatformEventOutboxRepository outboxRepository;
    @MockitoSpyBean
    private AttemptCodeReviewRepository reviews;
    @Autowired
    private AttemptRegradeRepository regrades;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;
    @MockitoBean
    private WorkspaceSolutionSnapshotProvider snapshots;
    @MockitoBean
    private InstructorTestFilesProvider instructorTests;
    @MockitoBean
    private RegradeRunner runner;
    @MockitoBean
    private MotorCorrectionPublisher motor;
    @MockitoBean
    private EventPublisher events;

    private AttemptEntity attempt;
    private EvaluationProfileEntity profile;

    @BeforeEach
    void attemptWithFinalCorrectionAndPublishedReview() {
        // This fixture contains an original published review, with no later revisions.
        doReturn(false).when(reviews).hasRevisions(any());
        seeder.seed();
        profile = evaluationProfileRepository.findFirstByNameAndActiveTrueOrderByVersionDesc("introductory")
                .orElseThrow();
        AttemptFixture fixture = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository);
        attempt = fixture.createAttempt(STUDENT);
        attempt.pinEvaluationProfile(profile.getId());
        attempt.recordSubmission(SHA);
        attemptRepository.save(attempt);

        EngineCorrectionEntity correction = correctionRepository.save(EngineCorrectionEntity.builder()
                .attempt(attempt).evaluationProfile(profile).profileVersion(profile.getVersion()).engineVersion("1")
                .status(EngineCorrectionStatus.COMPLETED).quality(new BigDecimal("87.50"))
                .suggestedVerdict("PASSED").feedback("Reduce the nesting").creationDatetime(BASE_TIME).build());
        dimensionRepository.save(CorrectionDimensionEntity.builder().engineCorrection(correction)
                .dimension("CORRECTNESS").source(CorrectionSource.SANDBOX).state("COMPLETED")
                .subScore(100.0).weight(60.0).contribution(60.0).evidence("{\"testsPassed\":1,\"testsTotal\":2}")
                .build());

        UUID review = UUID.randomUUID();
        jdbc.update("INSERT INTO attempt_code_reviews (review_id, attempt_id, submission_sha, reviewer_id, state,"
                + " created_at, updated_at, published_at) VALUES (?, ?, ?, ?, 'PUBLISHED', ?, ?, ?)", review,
                attempt.getId(), SHA, PROFESSOR, Timestamp.from(BASE_TIME), Timestamp.from(BASE_TIME),
                Timestamp.from(BASE_TIME));
        reviews.insertComment(new CodeComment(UUID.randomUUID(), review, MAIN, 2, 2, "Rename it.", "X",
                BASE_TIME, BASE_TIME));

        when(teachingMembership.teachingMembershipOf(any(), any())).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership("cohort-1", PROFESSOR,
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        when(snapshots.findFiles(attempt.getId())).thenReturn(Optional.of(List.of(
                SourceFile.builder().path(MAIN).content("a\nb\nc\n").build())));
        when(instructorTests.fetchTestFiles(anyString())).thenReturn(List.of(
                FileContent.builder().path("T.java").content("class T {}").build()));
        when(instructorTests.fetchLocalTestFiles(anyString(), any())).thenReturn(List.of(
                FileContent.builder().path("T.java").content("class T {}").build()));
        when(runner.run(any())).thenReturn(RegradeOutcome.finished(RegradeStatus.COMPLETED,
                new BigDecimal("72.50"), Verdict.NOT_PASSED, List.<FeedbackItem>of()));
    }

    @Test
    void aTeacherRegradeLeavesTheCorrectionTheStudentSeesAndTheMotorUntouched() throws Exception {
        String correctionBefore = studentCorrection();
        List<String> rowsBefore = correctionRows();
        long outboxBefore = outboxRepository.count();

        mockMvc.perform(post(regradesPath()).headers(user(PROFESSOR, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code_review_id\":\"" + onlyReview() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.quality").value(72.5));

        assertThat(regrades.findByAttempt(attempt.getId())).hasSize(1);
        assertThat(correctionRows()).isEqualTo(rowsBefore);
        assertThat(studentCorrection()).isEqualTo(correctionBefore);
        assertThat(outboxRepository.count()).isEqualTo(outboxBefore);
        verifyNoInteractions(motor, events);
    }

    private String studentCorrection() throws Exception {
        return mockMvc.perform(get(correctionPath()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private List<String> correctionRows() {
        return correctionRepository.findAll().stream()
                .filter(correction -> correction.getAttempt().getId().equals(attempt.getId()))
                .map(correction -> String.join("|", correction.getId().toString(),
                        correction.getStatus().name(), String.valueOf(correction.getQuality()),
                        correction.getSuggestedVerdict(), correction.getFeedback(),
                        String.valueOf(correction.getCreationDatetime()), String.valueOf(correction.getVersion())))
                .toList();
    }

    private UUID onlyReview() {
        return reviews.findPublished(attempt.getId()).get(0).reviewId();
    }

    private String correctionPath() {
        return "/api/practical-challenge/attempts/" + attempt.getId() + "/correction";
    }

    private String regradesPath() {
        return "/api/practical-challenge/assessment/attempts/" + attempt.getId() + "/regrades";
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
