package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TestExecutionJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Persists an evaluation into the correction schema: the execution, its test
 * results, the engine correction and one row per dimension, all in one
 * transaction. It is the piece an asynchronous transport reuses to store a
 * correction, since it only depends on the domain result.
 */
@Service
@RequiredArgsConstructor
public class EngineCorrectionWriter {

    /**
     * Stored attempts, locked to serialize the first evaluation of an attempt.
     */
    private final AttemptJpaRepository attemptRepository;

    /**
     * Stored executions.
     */
    private final ExecutionJpaRepository executionRepository;

    /**
     * Stored test results.
     */
    private final TestExecutionJpaRepository testExecutionRepository;

    /**
     * Stored engine corrections.
     */
    private final EngineCorrectionJpaRepository correctionRepository;

    /**
     * Stored correction dimensions.
     */
    private final CorrectionDimensionJpaRepository dimensionRepository;

    /**
     * Stored evaluation profiles.
     */
    private final EvaluationProfileJpaRepository profileRepository;

    /**
     * Maps the result to the correction entities.
     */
    private final EngineCorrectionMapper correctionMapper;

    /**
     * Maps the sandbox run to the execution entities.
     */
    private final ExecutionMapper executionMapper;
    /**
     * Finds the correction still waiting for its sandbox run, locking the
     * attempt row until the transaction ends. Two hand-overs of one frozen
     * attempt may race: the second waits and reuses the first one's row, so
     * a hand-over stores one correction and one execution.
     * @param attemptId the attempt's identifier
     * @return the newest {@code PARTIAL} correction, or empty when none
     */
    @Transactional
    public Optional<EngineCorrectionEntity> lockAndFindInFlight(String attemptId) {
        attemptRepository.findByIdForUpdate(attemptId);
        return correctionRepository.findFirstByAttemptIdAndStatusOrderByCreationDatetimeDesc(attemptId,
                EngineCorrectionStatus.PARTIAL);
    }

    /**
     * Stores an evaluation of an attempt.
     * @param attempt the attempt that was evaluated
     * @param profile the rubric the evaluation was scored with
     * @param result the domain evaluation
     * @return the stored correction; its execution id is the run's correlation id
     * @throws IllegalStateException if the profile version is not stored
     */
    @Transactional
    public EngineCorrectionEntity save(AttemptEntity attempt, EvaluationProfile profile, EngineResult result) {
        EvaluationProfileEntity profileEntity = profileRepository
                .findByNameAndVersion(profile.getId(), profile.getVersion())
                .orElseThrow(() -> new IllegalStateException(
                        "Evaluation profile not stored: " + profile.getId() + " v" + profile.getVersion()));
        Instant now = Instant.now();

        ExecutionEntity execution = executionRepository.save(
                executionMapper.toExecution(attempt, result.getRunnerResult(), now));
        if (executionMapper.retainRunnerResult(execution, result.getRunnerResult())) {
            executionRepository.save(execution);
        }
        testExecutionRepository.saveAll(executionMapper.toTestExecutions(execution, result.getRunnerResult()));

        EngineCorrectionEntity correction = correctionRepository.save(
                correctionMapper.toCorrection(attempt, profileEntity, execution, result, now));
        if (attempt.getGradingEvaluator() == ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM) {
            correction.markEvidenceOnly();
        }
        if (correction.isEvidenceOnly()
                && correction.getStatus() == EngineCorrectionStatus.NO_COMPILE) {
            correction.exposeCompilationFailure();
        }
        dimensionRepository.saveAll(correctionMapper.toDimensions(correction, result));
        return correction;
    }

    /**
     * Records the id of the sandbox run on the pending execution of a stored
     * correction, in its own short transaction: the sandbox hand-off runs with
     * no transaction open, so this write holds no connection during external I/O.
     * @param correctionId the id of the stored correction
     * @param sandboxExecutionId the id of the sandbox run
     * @throws IllegalStateException if the correction is not stored
     */
    @Transactional
    public void recordSandboxExecutionId(UUID correctionId, String sandboxExecutionId) {
        EngineCorrectionEntity correction = correctionRepository.findById(correctionId)
                .orElseThrow(() -> new IllegalStateException("Engine correction not stored: " + correctionId));
        ExecutionEntity execution = correction.getExecution();
        execution.recordSandboxExecutionId(sandboxExecutionId);
        executionRepository.save(execution);
    }
}
