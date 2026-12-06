package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingExecutionEvidenceReader;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

/**
 * Reads the aggregate sandbox facts already stored for a submission.
 *
 * <p>It never recomputes tests, reads a workspace or interprets model text. A completed
 * SUBMIT execution and its stored correctness evidence are required; an aborted run whose
 * reported outcomes cannot satisfy the aggregate invariants fails closed instead of
 * producing fabricated zeroes or a student grade.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class StoredGradingExecutionEvidence implements GradingExecutionEvidenceReader {

    /** Finished execution carrying the sandbox run identity. */
    private final ExecutionJpaRepository executions;
    /** Latest stored correction of the attempt. */
    private final EngineCorrectionJpaRepository corrections;
    /** Stored student-safe evidence of each dimension. */
    private final CorrectionDimensionJpaRepository dimensions;
    /** Existing evidence decoder, without a new JSON format. */
    private final EngineCorrectionMapper mapper;

    @Override
    public GradingInferenceRequest.ExecutionEvidence read(String attemptId) {
        var execution = executions.findFirstByAttemptIdAndTypeAndStatusOrderByCreationDatetimeDesc(
                        attemptId, ExecutionType.SUBMIT, ExecutionStatus.DONE)
                .orElseThrow(() -> new IllegalStateException("The attempt has no finished submission execution"));
        var correction = corrections.findByExecutionId(execution.getId())
                .orElseThrow(() -> new IllegalStateException("The submission has no stored evidence"));
        if (correction.getStatus() != EngineCorrectionStatus.COMPLETED) {
            throw new IllegalStateException("The stored evidence is not usable for grading");
        }
        var evidence = dimensions.findAllByEngineCorrectionId(correction.getId()).stream()
                .filter(row -> ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType.CORRECTNESS.name()
                        .equals(row.getDimension()))
                .findFirst()
                .flatMap(row -> mapper.readEvidence(row.getEvidence()))
                .orElseThrow(() -> new IllegalStateException("The submission has no correctness evidence"));
        int total = evidence.testsTotal() == null ? 0 : evidence.testsTotal();
        int passed = evidence.testsPassed() == null ? 0 : evidence.testsPassed();
        int timedOut = evidence.timedOutCount() == null ? 0 : evidence.timedOutCount();
        try {
            return new GradingInferenceRequest.ExecutionEvidence(execution.getSandboxExecutionId(),
                    total, total, passed, timedOut);
        } catch (IllegalArgumentException inconsistent) {
            throw new IllegalStateException("The stored execution evidence is inconsistent");
        }
    }
}
