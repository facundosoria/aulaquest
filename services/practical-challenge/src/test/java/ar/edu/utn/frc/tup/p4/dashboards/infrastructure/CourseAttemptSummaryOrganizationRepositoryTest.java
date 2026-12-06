package ar.edu.utn.frc.tup.p4.dashboards.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Every aggregate, including tutor rows without an organization column, follows the persisted attempt owner. */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
class CourseAttemptSummaryOrganizationRepositoryTest {
    private static final UUID OWN = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID FOREIGN = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final String COURSE = "shared-course";
    private static final Instant START = Instant.parse("2026-10-24T12:00:00Z");
    private static final Set<EngineCorrectionStatus> FINAL = Set.of(EngineCorrectionStatus.COMPLETED);
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private CourseAttemptSummaryRepository repository;
    private ChallengeTypeEntity challengeType;

    @BeforeEach
    void catalogs() {
        LanguageEntity language = LanguageEntity.builder().id("java").name("JAVA").build();
        entityManager.persist(language);
        ProfileEntity profile = ProfileEntity.builder().id("io").name("io").language(language)
                .version(1).active(true).build();
        entityManager.persist(profile);
        challengeType = ChallengeTypeEntity.builder().id("algorithms").profile(profile)
                .modificationDatetime(START).version(1).active(true).allowMultifile(true).build();
        entityManager.persist(challengeType);
    }

    @Test
    void everyAggregateExcludesForeignAttemptsEvenWithTheSameCourseId() {
        AttemptEntity own = attempt(OWN, 60);
        AttemptEntity foreign = attempt(FOREIGN, 600);
        tutor(own, COURSE);
        tutor(foreign, COURSE);
        tutor(own, "another-course");
        entityManager.flush();

        assertThat(repository.countByChallenge(COURSE, OWN)).singleElement()
                .satisfies(row -> assertThat(row.getAttempts()).isEqualTo(1));
        assertThat(repository.countPendingReview(COURSE, FINAL, OWN)).isEqualTo(1);
        assertThat(repository.submissionTimes(COURSE, OWN)).singleElement()
                .satisfies(row -> assertThat(row.getSubmittedAt()).isEqualTo(START.plusSeconds(60)));
        assertThat(repository.countTutorStudents(COURSE, OWN)).isEqualTo(1);
        assertThat(repository.countTutorInteractions(COURSE, OWN)).isEqualTo(1);
        assertThat(repository.countTutorAttempts(COURSE, OWN)).isEqualTo(1);
        assertThat(repository.countPendingReview(COURSE, FINAL, null)).isEqualTo(2);
        assertThat(repository.countTutorInteractions(COURSE, null)).isEqualTo(2);
        assertThat(repository.countTutorAttempts(COURSE, null)).isEqualTo(2);
    }

    @Test
    void gradesAreAveragedOnlyWithinTheOrganization() {
        AttemptEntity own = attempt(OWN, 60);
        AttemptEntity foreign = attempt(FOREIGN, 600);
        EvaluationProfileEntity profile = EvaluationProfileEntity.builder().name("test").version(1)
                .language(ProgrammingLanguage.JAVA).active(true).build();
        entityManager.persist(profile);
        correction(own, profile, 80);
        correction(foreign, profile, 20);
        entityManager.flush();

        assertThat(repository.averageScoreByChallenge(COURSE, FINAL, OWN)).singleElement()
                .satisfies(row -> assertThat(row.getAverageScore()).isEqualTo(80.0));
        assertThat(repository.averageScoreByChallenge(COURSE, FINAL, null)).singleElement()
                .satisfies(row -> assertThat(row.getAverageScore()).isEqualTo(50.0));
        assertThat(repository.countPendingReview(COURSE, FINAL, OWN)).isZero();
    }

    @Test
    void aCourseWithoutTeacherKeyCountsNoFallbacks() {
        AttemptEntity own = attempt(OWN, 60);
        inference(own, "NO_TEACHER_KEY");
        inference(own, null);
        entityManager.flush();

        assertThat(repository.teacherKeyFallbacksByChallenge(COURSE, START, OWN)).isEmpty();

        inference(own, "TEACHER_KEY_REJECTED");
        entityManager.flush();

        assertThat(repository.teacherKeyFallbacksByChallenge(COURSE, START, OWN)).singleElement()
                .satisfies(row -> assertThat(row.getTotal()).isEqualTo(1L));
    }

    private void inference(AttemptEntity attempt, String fallbackReason) {
        entityManager.createNativeQuery("insert into llm_grading_inferences (inference_id, attempt_id,"
                + " practical_challenge_id, llm_grading_version_id, execution_id, generation, submitted_sha,"
                + " sandbox_execution_id, payload_hash, prompt_template_version, state, dispatch_count, attempt_no,"
                + " created_at, updated_at, retention_hold, feedback_draft_open, fallback_reason)"
                + " values (?1, ?2, ?3, ?4, ?5, 1, ?6, 'run', ?7, 'v6', 'COMPLETED', 1, 1, ?8, ?8, false, false, ?9)")
                .setParameter(1, UUID.randomUUID()).setParameter(2, attempt.getId())
                .setParameter(3, attempt.getPracticalChallenge().getId()).setParameter(4, UUID.randomUUID())
                .setParameter(5, UUID.randomUUID()).setParameter(6, "a".repeat(40)).setParameter(7, "b".repeat(64))
                .setParameter(8, java.sql.Timestamp.from(START.plusSeconds(120))).setParameter(9, fallbackReason)
                .executeUpdate();
    }

    private AttemptEntity attempt(UUID organization, int seconds) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(UUID.randomUUID().toString())
                .challengeId("same-challenge").organizationId(organization).challengeType(challengeType)
                .statement("Test").repositoryUrl("https://github.com/org/template").creationDatetime(START)
                .version(1).build();
        entityManager.persist(challenge);
        AttemptEntity attempt = AttemptEntity.builder().id(UUID.randomUUID().toString()).organizationId(organization)
                .practicalChallenge(challenge).courseCohortId(COURSE).studentId(UUID.randomUUID().toString())
                .creationDatetime(START).submissionDatetime(START.plusSeconds(seconds)).build();
        entityManager.persist(attempt);
        return attempt;
    }

    private void tutor(AttemptEntity attempt, String course) {
        var request = new TutorInteractionRequest(attempt.getId(), attempt.getStudentId(), "Help", UUID.randomUUID(),
                null, null);
        var command = new TutorMessageCommand(attempt.getId(), attempt.getPracticalChallenge().getId(), course,
                attempt.getStudentId(), ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, TutorRiskLevel.LOW,
                "Help", null, null);
        entityManager.persist(new TutorInteractionEntity(request, command));
    }

    private void correction(AttemptEntity attempt, EvaluationProfileEntity profile, int quality) {
        entityManager.persist(EngineCorrectionEntity.builder().attempt(attempt).evaluationProfile(profile)
                .status(EngineCorrectionStatus.COMPLETED).quality(BigDecimal.valueOf(quality))
                .creationDatetime(START).build());
    }
}
