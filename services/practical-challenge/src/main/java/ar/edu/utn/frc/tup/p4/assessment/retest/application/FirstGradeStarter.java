package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.PlanRegradeProfiles;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeInputs;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestSandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionWriter;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Gives an attempt that has no grade its first one, against the tests the challenge has now, through the ordinary
 * pipeline.
 *
 * <p>It does what the ordinary evaluation does and changes only the identity of the run: the delivered code goes
 * to the sandbox under a label of its own, and a partial correction of the attempt is stored with the id of that
 * execution. From there nothing is special. The result notice finds the correction by the id of the execution, the
 * pipeline completes it, computes the quality and tells the Motor with {@code CHALLENGE_CORRECTED}; and the
 * sweeper, seeing an execution id, only reconciles the run and never sends the pinned content of the first
 * dispatch again.
 *
 * <p>The run is sent before the correction is stored. If the send fails nothing is left behind that the sweeper
 * could send again with the old tests; if storing fails after a successful send, the same label answers with the
 * same run when the item is tried again.
 */
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@SuppressWarnings("PMD.CommentSize")
public class FirstGradeStarter {

    /** Attempts, with their challenge loaded for the sandbox request. */
    private final AttemptJpaRepository attempts;

    /** Read-only inputs: the pinned rubric and the delivered files. */
    private final RegradeInputs inputs;

    /** Engine facade that yields the static part of the partial correction. */
    private final EngineService engine;

    /** Stores the partial correction and the id of its execution. */
    private final EngineCorrectionWriter writer;

    /** Sends the delivered code to the sandbox under the identity of the retest. */
    private final RetestSandboxDispatcher dispatcher;

    /** Resolves the profile of an attempt owned by a global plan, which has no pinned rubric. */
    private final PlanRegradeProfiles planProfiles;

    /** Makes the correction and the id of its execution one transaction. */
    private final TransactionTemplate transaction;

    /**
     * Creates the starter.
     * @param attemptRepository attempts
     * @param regradeInputs read-only inputs of the run
     * @param engineService the engine facade
     * @param correctionWriter stores the partial correction
     * @param retestDispatcher sends the code to the sandbox
     * @param plans resolves the profile of an attempt owned by a global plan
     * @param transactionTemplate transaction around the correction
     */
    @Autowired
    public FirstGradeStarter(AttemptJpaRepository attemptRepository, RegradeInputs regradeInputs,
            EngineService engineService, EngineCorrectionWriter correctionWriter,
            RetestSandboxDispatcher retestDispatcher, PlanRegradeProfiles plans,
            TransactionTemplate transactionTemplate) {
        this.attempts = attemptRepository;
        this.inputs = regradeInputs;
        this.engine = engineService;
        this.writer = correctionWriter;
        this.dispatcher = retestDispatcher;
        this.planProfiles = plans;
        this.transaction = transactionTemplate;
    }

    /**
     * Creates the starter without the plan profile, for tests that only exercise the pinned rubric.
     * @param attemptRepository attempts
     * @param regradeInputs read-only inputs of the run
     * @param engineService the engine facade
     * @param correctionWriter stores the partial correction
     * @param retestDispatcher sends the code to the sandbox
     * @param transactionTemplate transaction around the correction
     */
    public FirstGradeStarter(AttemptJpaRepository attemptRepository, RegradeInputs regradeInputs,
            EngineService engineService, EngineCorrectionWriter correctionWriter,
            RetestSandboxDispatcher retestDispatcher, TransactionTemplate transactionTemplate) {
        this(attemptRepository, regradeInputs, engineService, correctionWriter, retestDispatcher,
                attempt -> Optional.empty(), transactionTemplate);
    }

    /**
     * Starts the first correction of an attempt.
     * @param attemptId the attempt
     * @param itemId the retest item, whose id names the run
     * @return the id of the partial correction the ordinary pipeline will complete
     * @throws RegradeConflictException if the attempt has no delivered commit or pins its own baselines
     */
    public UUID start(String attemptId, UUID itemId) {
        return start(attemptId, itemId, null);
    }

    /**
     * Starts the first correction of an attempt against a fixed tests commit: the one the retest batch pinned.
     * @param attemptId the attempt
     * @param itemId the retest item, whose id names the run
     * @param testsSha the tests commit to run against, or null for the tests the challenge has now
     * @return the id of the partial correction the ordinary pipeline will complete
     * @throws RegradeConflictException if the attempt has no delivered commit or pins its own baselines
     */
    public UUID start(String attemptId, UUID itemId, String testsSha) {
        AttemptEntity attempt = attempts.findByIdWithEvaluationContext(attemptId)
                .orElseThrow(() -> new IllegalStateException("Attempt not found: " + attemptId));
        if (attempt.getSubmittedSha() == null) {
            throw new RegradeConflictException("The attempt has no submission to grade.");
        }
        if (inputs.references(attempt) != null || inputs.refactoringReferences(attempt) != null) {
            throw new RegradeConflictException("A challenge that pins its own baselines cannot be graded again yet.");
        }
        EvaluationProfile profile = planProfiles.forPlanAttempt(attempt).orElseGet(() -> inputs.profile(attempt));
        List<SourceFile> files = inputs.files(attemptId);
        String executionId = testsSha == null ? dispatcher.dispatch(attempt, itemId.toString(), profile)
                : dispatcher.dispatch(attempt, itemId.toString(), profile, testsSha);
        EngineResult partial = engine.evaluateStatic(files, profile);
        EngineCorrectionEntity correction = transaction.execute(status -> {
            EngineCorrectionEntity saved = writer.save(attempt, profile, partial);
            writer.recordSandboxExecutionId(saved.getId(), executionId);
            return saved;
        });
        return correction.getId();
    }
}
