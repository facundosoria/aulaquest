package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * Use case for dispatching a student's already-frozen solution to the
 * engine's evaluation pipeline, which owns the actual sandbox dispatch.
 * Freezing the attempt as submitted is the caller's responsibility (see
 * {@link SubmitService}), so this service trusts that the attempt is no
 * longer in progress and just runs the evaluation.
 *
 * <p>By the time {@code execute} runs, {@link SubmitService}'s own freeze
 * transaction has already committed and closed, so the attempt is always
 * read through {@link AttemptJpaRepository#findByIdWithEvaluationContext}
 * (a fetch-join), never a plain {@code findById} plus lazy navigation.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptExecutionService {

    /**
     * Attempt repository, used to resolve the challenge's language with its
     * full chain fetched eagerly (see the class Javadoc for why).
     */
    private final AttemptJpaRepository attemptRepository;

    /**
     * Runs the evaluation, including the sandbox dispatch.
     */
    private final EvaluationService evaluationService;

    /**
     * Completes in place the hand-over of an attempt whose partial correction never got a Sandbox run.
     */
    private final PartialCorrectionRedispatcher partialRedispatcher;

    /**
     * Dispatches the student's solution for sandbox execution. When a previous dispatch of the same
     * attempt stored its {@code PARTIAL} correction but the Sandbox never took the solution, that
     * correction is completed in place ({@link PartialCorrectionRedispatcher}) instead of evaluating
     * and storing the attempt a second time.
     * @param attemptId the id of the already-frozen attempt
     * @param solutionFiles the student's solution files
     * @param submissionDatetime the instant the attempt was frozen
     * @return the outcome of the submission
     */
    public AttemptExecutionResponse execute(String attemptId, List<FileContent> solutionFiles,
            Instant submissionDatetime) {
        AttemptEntity attempt = attemptRepository.findByIdWithEvaluationContext(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        String storedLanguage = attempt.getPracticalChallenge().getChallengeType().getProfile().getLanguage().getName();
        ProgrammingLanguage language = ProgrammingLanguage.fromStoredName(storedLanguage)
                .orElseThrow(() -> new IllegalStateException("The stored language is not supported: " + storedLanguage));

        EvaluationRequest request = EvaluationRequest.builder()
                .submissionId(attemptId)
                .challengeId(attempt.getPracticalChallenge().getId())
                .language(language)
                .profileId(attempt.getPracticalChallenge().getEvaluationProfileName())
                .files(solutionFiles.stream()
                        .map(file -> EvaluationRequest.SourceFileRequest.builder()
                                .path(file.getPath())
                                .content(file.getContent())
                                .build())
                        .toList())
                .build();

        EngineResultStatus status = partialRedispatcher.redispatch(request)
                ? EngineResultStatus.PARTIAL_PENDING
                : evaluationService.evaluate(request, attempt.getStudentId(), true).getStatus();

        return AttemptExecutionResponse.builder()
                .attemptId(attemptId)
                .status(status)
                .submissionDatetime(submissionDatetime)
                .build();
    }
}
