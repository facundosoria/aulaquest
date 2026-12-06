package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * JPA repository for {@link ExecutionEntity}.
 */
public interface ExecutionJpaRepository extends JpaRepository<ExecutionEntity, UUID> {

    /**
     * Finds committed LLM evidence whose preparation is not reserved yet.
     * @param page bounded page of candidates
     * @return sandbox execution ids, oldest first
     */
    @org.springframework.data.jpa.repository.Query("select e.sandboxExecutionId from ExecutionEntity e "
            + "join e.attempt a where a.gradingEvaluator = ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM "
            + "and e.status = ar.edu.utn.frc.tup.p4.enums.ExecutionStatus.DONE "
            + "and e.type = ar.edu.utn.frc.tup.p4.enums.ExecutionType.SUBMIT "
            + "and e.sandboxExecutionId is not null "
            + "and exists (select c.id from EngineCorrectionEntity c where c.execution = e "
            + "and c.evidenceOnly = true and c.status = ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.COMPLETED) "
            + "and not exists (select i.id from LlmGradingInferenceEntity i where i.attemptId = a.id) "
            + "and not exists (select t.id from TeacherCorrectionEntity t where t.attempt = a) "
            + "order by e.creationDatetime")
    java.util.List<String> findUnroutedGradingRuns(org.springframework.data.domain.Pageable page);

    /**
     * Finds the execution a sandbox run was recorded on. It is how the
     * completion notice of the sandbox finds the pending correction.
     * @param sandboxExecutionId the id of the run within the sandbox
     * @return the execution, or empty if no execution carries that id
     * @throws org.springframework.dao.IncorrectResultSizeDataAccessException
     *         when several carry the id; the list variant below is for that
     */
    Optional<ExecutionEntity> findBySandboxExecutionId(String sandboxExecutionId);

    /**
     * Finds every execution a sandbox run was recorded on. The sandbox
     * answers one hand-over with one run id and the column has no unique
     * constraint, so a run can own several executions; readers must choose.
     * @param sandboxExecutionId the id of the run within the sandbox
     * @return the executions carrying that id, oldest first
     */
    java.util.List<ExecutionEntity> findAllBySandboxExecutionIdOrderByCreationDatetimeAsc(
            String sandboxExecutionId);

    /**
     * Finds the newest execution of an attempt for a given type and status.
     * @param attemptId owning attempt
     * @param type execution type
     * @param status execution status
     * @return newest matching execution, or empty when none exists
     */
    Optional<ExecutionEntity> findFirstByAttemptIdAndTypeAndStatusOrderByCreationDatetimeDesc(
            String attemptId, ExecutionType type, ExecutionStatus status);
}
