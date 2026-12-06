package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.ReviewMode;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewPackageResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Composes the review package the teacher delivery tab reads: the frozen commit, how the delivery
 * is reviewed and the summary of the correction cases. The files, diff and correction have their
 * own endpoints; this package is the gate for the desktop entry.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptReviewPackageService {

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Review mode of the delivery. */
    private final ReviewModeResolver modes;

    /** Visible cases of the correction. */
    private final ReviewTestsService tests;

    /** Corrections of the attempts, to tell whether one exists. */
    private final EngineCorrectionJpaRepository corrections;

    /**
     * Creates the service.
     * @param attemptRepository attempts
     * @param modeResolver review mode
     * @param testsService correction cases
     * @param correctionRepository corrections
     */
    public AttemptReviewPackageService(AttemptJpaRepository attemptRepository, ReviewModeResolver modeResolver,
            ReviewTestsService testsService, EngineCorrectionJpaRepository correctionRepository) {
        this.attempts = attemptRepository;
        this.modes = modeResolver;
        this.tests = testsService;
        this.corrections = correctionRepository;
    }

    /**
     * Builds the package of an attempt.
     * @param attemptId the attempt
     * @return the package
     * @throws AttemptNotFoundException when the attempt does not exist
     */
    @Transactional(readOnly = true)
    public ReviewPackageResponse packageOf(String attemptId) {
        AttemptEntity attempt = attempts.findByIdWithEvaluationContext(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        String submittedSha = normalize(attempt.getSubmittedSha());
        ReviewMode mode = modes.resolve(attempt);
        List<ReviewTestCase> cases = tests.casesOf(attemptId);
        return new ReviewPackageResponse(
                attempt.getId(),
                attempt.getStudentId(),
                null,
                attempt.getStudentLegajo(),
                attempt.getAttemptOrdinal(),
                attempt.getPracticalChallenge() == null ? null : attempt.getPracticalChallenge().getId(),
                null,
                submittedSha,
                attempt.getSubmissionDatetime(),
                mode,
                submittedSha != null,
                corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(attemptId,
                        EngineCorrectionStatus.PARTIAL).isPresent(),
                summaryOf(cases));
    }

    private static ReviewPackageResponse.Tests summaryOf(List<ReviewTestCase> cases) {
        if (cases.isEmpty()) {
            return null;
        }
        long passed = cases.stream().filter(test -> "PASSED".equals(test.status())).count();
        long failed = cases.stream().filter(test -> "FAILED".equals(test.status())).count();
        long skipped = cases.stream().filter(test -> "SKIPPED".equals(test.status())).count();
        return new ReviewPackageResponse.Tests(cases.size(), (int) passed, (int) failed, (int) skipped);
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
