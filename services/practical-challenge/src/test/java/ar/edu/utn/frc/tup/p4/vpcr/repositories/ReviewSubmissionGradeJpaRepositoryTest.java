package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionGradeEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Persistence contract of the VPCR submission grade. */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class ReviewSubmissionGradeJpaRepositoryTest {
    @Autowired
    private ReviewSubmissionJpaRepository submissions;
    @Autowired
    private ReviewSubmissionGradeJpaRepository grades;

    @Test
    void persistsAndReadsTheLatestAutomaticGrade() {
        ReviewSubmissionEntity submission = submissions.saveAndFlush(ReviewSubmissionEntity.builder()
                .attemptId("attempt-1")
                .decision("COMMENT_ONLY")
                .contentHash("a".repeat(64))
                .submittedAt(Instant.now())
                .build());
        grades.saveAndFlush(ReviewSubmissionGradeEntity.builder()
                .submission(submission)
                .attemptId("attempt-1")
                .revision(1)
                .source(ReviewSubmissionGradeEntity.AUTOMATIC)
                .quality(new BigDecimal("50.00"))
                .algorithmVersion("vpcr-auto-v1")
                .details("{}")
                .gradedAt(Instant.now())
                .build());

        ReviewSubmissionGradeEntity found = grades
                .findFirstByAttemptIdOrderByRevisionDesc("attempt-1")
                .orElseThrow();

        assertEquals(new BigDecimal("50.00"), found.getQuality());
        assertEquals(ReviewSubmissionGradeEntity.AUTOMATIC, found.getSource());
        assertEquals(1, found.getRevision());
        assertThrows(DataIntegrityViolationException.class, () -> grades.saveAndFlush(
                ReviewSubmissionGradeEntity.builder()
                        .submission(submission)
                        .attemptId("attempt-1")
                        .revision(1)
                        .source(ReviewSubmissionGradeEntity.AUTOMATIC)
                        .quality(new BigDecimal("50.00"))
                        .algorithmVersion("vpcr-auto-v1")
                        .details("{}")
                        .gradedAt(Instant.now())
                        .build()));
    }
}
