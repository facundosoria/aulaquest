package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingAnchorEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionGradeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionGradeJpaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Persistence and Motor announcement of an automatic VPCR grade. */
class ReviewSubmissionGraderTest {
    private static final String FILE = "src/Main.java";
    private final ReviewSubmissionGradeJpaRepository grades = mock(ReviewSubmissionGradeJpaRepository.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final MotorCorrectionPublisher publisher = mock(MotorCorrectionPublisher.class);
    private final ReviewSubmissionGrader grader = new ReviewSubmissionGrader(grades, attempts, publisher,
            new ObjectMapper());
    private AttemptEntity attempt;
    private ReviewSubmissionEntity submission;
    private ReviewContentVersionEntity version;

    @BeforeEach
    void setUp() {
        attempt = mock(AttemptEntity.class);
        when(attempt.getId()).thenReturn("attempt-1");
        submission = ReviewSubmissionEntity.builder()
                .id(UUID.randomUUID())
                .attemptId("attempt-1")
                .decision("REQUEST_CHANGES")
                .status("SUBMITTED")
                .contentHash("a".repeat(64))
                .comments(List.of(comment("NEW", 3, 3)))
                .build();
        ReviewExpectedFindingEntity finding = finding("NEW", 3, 3);
        version = ReviewContentVersionEntity.builder()
                .id(UUID.randomUUID())
                .status("READY")
                .diff("[]")
                .expectedFindings(List.of(finding))
                .build();
    }

    @Test
    void storesTheQualityAndAnnouncesItToMotor() {
        ReviewSubmissionGradeEntity grade = grader.grade(attempt, submission, version);

        ArgumentCaptor<ReviewSubmissionGradeEntity> saved = ArgumentCaptor.forClass(
                ReviewSubmissionGradeEntity.class);
        verify(grades).save(saved.capture());
        assertEquals(ReviewSubmissionGradeEntity.AUTOMATIC, saved.getValue().getSource());
        assertEquals(1, saved.getValue().getRevision());
        assertEquals(new BigDecimal("100.00"), saved.getValue().getQuality());
        assertEquals(ReviewSubmissionMatcher.ALGORITHM_VERSION, saved.getValue().getAlgorithmVersion());
        assertEquals(grade, saved.getValue());
        assertTrue(saved.getValue().getDetails().contains("\"matched\":1"));
        assertTrue(saved.getValue().getDetails().contains("\"severity\":\"MAJOR\""));
        assertTrue(saved.getValue().getDetails().contains("\"weighting\":\"equal\""));
        assertTrue(saved.getValue().getDetails().contains("\"missed_finding_ids\":[]"));
        verify(attempt).recordInlineQuality(new BigDecimal("100.00"));
        verify(attempts).save(attempt);
        verify(publisher).publish("attempt-1", EngineCorrectionStatus.COMPLETED,
                new BigDecimal("100.00"), null);
    }

    @Test
    void rejectsContentWithoutExpectedFindingsBeforePersisting() {
        version = ReviewContentVersionEntity.builder()
                .id(UUID.randomUUID())
                .status("READY")
                .diff("[]")
                .expectedFindings(List.of())
                .build();

        assertThrows(VpcrValidationException.class, () -> grader.grade(attempt, submission, version));
        verify(grades, never()).save(any());
        verify(attempt, never()).recordInlineQuality(any());
        verify(publisher, never()).publish(any(), any(), any(), any());
    }

    private static ReviewExpectedFindingEntity finding(String side, int start, int end) {
        ReviewExpectedFindingEntity finding = ReviewExpectedFindingEntity.builder()
                .id(UUID.randomUUID())
                .title("Finding")
                .severity("MAJOR")
                .filePath(FILE)
                .build();
        ReviewExpectedFindingAnchorEntity anchor = ReviewExpectedFindingAnchorEntity.builder()
                .finding(finding)
                .position(0)
                .side(side)
                .startLine(start)
                .endLine(end)
                .diffHash("vpcr-diff-v1:sha256:" + "0".repeat(64))
                .fingerprint("vpcr-anchor-v1:sha256:" + "0".repeat(64))
                .stale(false)
                .build();
        finding.getAnchors().add(anchor);
        return finding;
    }

    private static ReviewCommentEntity comment(String side, int start, int end) {
        return ReviewCommentEntity.builder()
                .id(UUID.randomUUID())
                .targetType("FILE")
                .filePath(FILE)
                .side(side)
                .startLine(start)
                .endLine(end)
                .severity("MAJOR")
                .body("Comment")
                .build();
    }
}
