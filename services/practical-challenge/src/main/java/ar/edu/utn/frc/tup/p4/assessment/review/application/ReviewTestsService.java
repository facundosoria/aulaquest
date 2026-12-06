package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.services.StoredRunnerResult;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Reads the per-test detail the correction already ran, so the reviewer sees the same cases the
 * student was graded on. Hidden suites are filtered out: a teacher never sees a test the contract
 * hides from the student.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ReviewTestsService {

    /** Corrections of the attempts. */
    private final EngineCorrectionJpaRepository corrections;

    /**
     * Creates the service.
     * @param correctionRepository corrections of the attempts
     */
    public ReviewTestsService(EngineCorrectionJpaRepository correctionRepository) {
        this.corrections = correctionRepository;
    }

    /**
     * Lists the visible cases of the newest correction.
     * @param attemptId the attempt
     * @return the cases, empty when the attempt has no correction or no retained run
     */
    @Transactional(readOnly = true)
    public List<ReviewTestCase> casesOf(String attemptId) {
        return corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(attemptId,
                        EngineCorrectionStatus.PARTIAL)
                .flatMap(ReviewTestsService::runnerResultOf)
                .map(run -> run.getCases().stream()
                        .filter(ReviewTestsService::isVisible)
                        .map(ReviewTestsService::toView)
                        .toList())
                .orElseGet(List::of);
    }

    private static Optional<RunnerResult> runnerResultOf(EngineCorrectionEntity correction) {
        if (correction.getExecution() == null) {
            return Optional.empty();
        }
        return StoredRunnerResult.read(correction.getExecution().getRunnerResult())
                .flatMap(StoredRunnerResult::toRunnerResult);
    }

    private static boolean isVisible(CaseResult result) {
        return result.getVisibility() == null || !result.getVisibility().hidesIndividualTests();
    }

    private static ReviewTestCase toView(CaseResult result) {
        String name = result.getDisplayName() == null || result.getDisplayName().isBlank()
                ? result.getCaseId()
                : result.getDisplayName();
        return new ReviewTestCase(name, statusOf(result), durationOf(result), messageOf(result));
    }

    private static String statusOf(CaseResult result) {
        if (result.isPassed()) {
            return "PASSED";
        }
        if (result.isNotExecuted() || result.isIgnored()) {
            return "SKIPPED";
        }
        return "FAILED";
    }

    private static Long durationOf(CaseResult result) {
        return result.isTimeUnknown() ? null : result.getExecutionTimeMs();
    }

    private static String messageOf(CaseResult result) {
        if (result.getExceptionType() != null && !result.getExceptionType().isBlank()) {
            return result.getExceptionType();
        }
        return result.getFailureKind() == null ? null : result.getFailureKind().name();
    }
}
