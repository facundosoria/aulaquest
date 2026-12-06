package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.input.SandboxRequestMapper;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.sweeper.PartialCorrectionStore;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Completes, in place, the hand-over of a frozen attempt whose {@code PARTIAL} correction was stored
 * but never got a Sandbox run id (the Sandbox was down when the engine tried to reach it). The
 * solution is handed over again for that same correction and the id of the run is recorded on it, so
 * a retry never stores a second correction, never freezes the attempt again and never publishes an
 * event. The attempt id stays the correlation (idempotency) key of the Sandbox request, so a hand-over
 * the Sandbox did take but whose answer was lost is deduplicated on its side.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PartialCorrectionRedispatcher {

    /**
     * Stored corrections, read to find the one waiting for its Sandbox run.
     */
    private final EngineCorrectionJpaRepository corrections;

    /**
     * Rebuilds the rubric of the stored correction.
     */
    private final PartialCorrectionStore store;

    /**
     * The engine, whose dispatcher hands a solution to the Sandbox.
     */
    private final EngineService engineService;

    /**
     * Validates the solution the same way the first evaluation did.
     */
    private final SandboxRequestMapper requestMapper;

    /**
     * Records the run id on the stored correction.
     */
    private final EngineCorrectionWriter correctionWriter;

    /**
     * Hands the solution over again for the {@code PARTIAL} correction of the attempt that has no
     * Sandbox run id, if there is one.
     * @param request the solution of the attempt; its submission id is the attempt id
     * @return {@code true} when a stored correction was waiting and the hand-over was tried again
     *         (whether or not the Sandbox answered with a run id), {@code false} when there was none
     * @throws ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException if the engine can
     *         never accept this solution (for example beyond its file cap)
     * @throws IllegalStateException if the rubric of the stored correction cannot be read, so the
     *         caller retries instead of storing a second correction
     */
    public boolean redispatch(EvaluationRequest request) {
        String attemptId = request.getSubmissionId();
        List<UUID> waiting = corrections.findUnacknowledgedPartialIds(attemptId, PageRequest.ofSize(1));
        if (waiting.isEmpty()) {
            return false;
        }
        UUID correctionId = waiting.get(0);
        EvaluationProfile profile = store.findProfile(correctionId).orElseThrow(() -> new IllegalStateException(
                "The rubric of the stored correction " + correctionId + " of attempt " + attemptId
                        + " cannot be read"));
        List<SourceFile> files = requestMapper.toSourceFiles(request);
        String testsSha = store.pinnedTests(correctionId);
        DispatchOutcome outcome = testsSha == null ? engineService.dispatchOnly(attemptId, files, profile)
                : engineService.dispatchOnly(attemptId, files, profile, testsSha);
        if (outcome.isPending() && outcome.getSandboxExecutionId() != null) {
            correctionWriter.recordSandboxExecutionId(correctionId, outcome.getSandboxExecutionId());
            log.info("The solution of attempt {} was handed to the Sandbox again for correction {}", attemptId,
                    correctionId);
        } else {
            log.warn("The solution of attempt {} could not be handed to the Sandbox again yet; the correction {} "
                    + "stays without a run", attemptId, correctionId);
        }
        return true;
    }
}
