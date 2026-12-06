package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionGradeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionGradeJpaRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Grades a submitted VPCR review against the expected findings of its pinned content. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ReviewSubmissionGrader {
    /** First grade revision. */
    private static final int FIRST_REVISION = 1;

    /** Automatic grade storage. */
    private final ReviewSubmissionGradeJpaRepository grades;

    /** Attempt persistence, to mirror the inline quality. */
    private final AttemptJpaRepository attempts;

    /** Motor correction publisher. */
    private final MotorCorrectionPublisher motorPublisher;

    /** JSON mapper used for the private matching detail. */
    private final ObjectMapper mapper;

    /**
     * Creates the grader.
     * @param gradeRepository automatic grade storage
     * @param attemptRepository attempt persistence
     * @param correctionPublisher Motor correction publisher
     * @param objectMapper JSON mapper
     */
    public ReviewSubmissionGrader(ReviewSubmissionGradeJpaRepository gradeRepository,
            AttemptJpaRepository attemptRepository, MotorCorrectionPublisher correctionPublisher,
            ObjectMapper objectMapper) {
        this.grades = gradeRepository;
        this.attempts = attemptRepository;
        this.motorPublisher = correctionPublisher;
        this.mapper = objectMapper;
    }

    /**
     * Grades a stored submission and publishes its quality to Motor.
     * @param attempt the frozen attempt
     * @param submission the persisted submission with its comments
     * @param version the pinned content version with its expected findings
     * @return the stored automatic grade
     */
    public ReviewSubmissionGradeEntity grade(AttemptEntity attempt, ReviewSubmissionEntity submission,
            ReviewContentVersionEntity version) {
        List<ReviewExpectedFindingEntity> findings = version.getExpectedFindings();
        ReviewSubmissionMatcher.Outcome outcome = ReviewSubmissionMatcher.grade(findings,
                submission.getComments());
        BigDecimal quality = outcome.quality();
        ReviewSubmissionGradeEntity grade = ReviewSubmissionGradeEntity.builder()
                .submission(submission)
                .attemptId(attempt.getId())
                .revision(FIRST_REVISION)
                .source(ReviewSubmissionGradeEntity.AUTOMATIC)
                .quality(quality)
                .algorithmVersion(ReviewSubmissionMatcher.ALGORITHM_VERSION)
                .details(details(outcome, findings))
                .gradedAt(Instant.now())
                .build();
        grades.save(grade);
        attempt.recordInlineQuality(quality);
        attempts.save(attempt);
        motorPublisher.publish(attempt.getId(), EngineCorrectionStatus.COMPLETED, quality, null);
        return grade;
    }

    private String details(ReviewSubmissionMatcher.Outcome outcome,
            List<ReviewExpectedFindingEntity> findings) {
        List<ReviewExpectedFindingEntity> expected = findings == null ? List.of() : findings;
        Set<UUID> matchedIds = Set.copyOf(outcome.matchedFindingIds());
        List<Map<String, Object>> expectedDetails = expected.stream().map(finding -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", finding.getId());
            item.put("severity", finding.getSeverity());
            item.put("matched", matchedIds.contains(finding.getId()));
            return item;
        }).toList();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("algorithm", ReviewSubmissionMatcher.ALGORITHM_VERSION);
        details.put("matched", outcome.matched());
        details.put("total", outcome.total());
        details.put("expected_findings", expectedDetails);
        details.put("expected_finding_ids", outcome.expectedFindingIds());
        details.put("matched_finding_ids", outcome.matchedFindingIds());
        details.put("missed_finding_ids", outcome.expectedFindingIds().stream()
                .filter(id -> !matchedIds.contains(id)).toList());
        details.put("matched_comment_ids", outcome.matchedCommentIds());
        details.put("weighting", "equal");
        details.put("range_tolerance_lines", ReviewSubmissionMatcher.RANGE_TOLERANCE_LINES);
        try {
            return mapper.writeValueAsString(details);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Unable to serialize the VPCR grade detail", failure);
        }
    }
}
