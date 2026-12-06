package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AiEvaluationRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptAiEvaluationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptAiEvaluationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Receives the deferred Tema 07 AI usage evaluation forwarded by Tema 05.
 *
 * <p>Persists every distinct source event durably before answering, deduplicates on the original
 * Tema 07 identity, and keeps terminal states over late deferred ones. A reception never
 * recalculates an already published reward: facts arriving after the closure are only
 * registered. When the technical correction is already stored and waiting, a terminal fact
 * triggers the single reward finalization through {@link AttemptRewardFinalizer}.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptAiEvaluationService {

    /** Reception outcome logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptAiEvaluationService.class);

    /** Maximum tutor rubric score accepted from Tema 05. */
    private static final int MAX_AI_SCORE = 100;

    /** Reception outcomes. */
    public enum Outcome {
        /** Fact stored, counterpart still missing. */
        STORED,
        /** Identical redelivery without new effects. */
        DUPLICATE,
        /** Terminal fact stored over an older terminal state with identical effect. */
        EFFECTIVE_DUPLICATE,
        /** Deferred fact stored for audit while a terminal state stays effective. */
        SUPERSEDED,
        /** Waiting correction closed with this terminal fact. */
        FINALIZED,
        /** Fact registered on an already closed attempt without touching rewards. */
        LATE_REGISTERED
    }

    /** Locked attempt state lookup. */
    private final AttemptRepository attempts;
    /** Challenge type lookup. */
    private final ChallengeRepository challenges;
    /** Durable AI evaluation facts. */
    private final AttemptAiEvaluationRepository aiEvaluations;
    /** Single deferred reward finalization. */
    private final AttemptRewardFinalizer finalizer;

    /**
     * Receives one AI evaluation fact for an attempt.
     *
     * @param attemptId Motor attempt identity from the URL
     * @param request forwarded evaluation
     * @return reception outcome; every outcome answers success once persisted
     */
    @Transactional
    public Outcome receive(UUID attemptId, AiEvaluationRequest request) {
        return receive(attemptId, request, null);
    }

    /** Receives an evaluation restricted to the organization from the Gateway.
     * @param attemptId attempt identity
     * @param request forwarded evaluation
     * @param organizationId authenticated organization
     * @return reception outcome
     */
    @Transactional
    public Outcome receive(UUID attemptId, AiEvaluationRequest request, UUID organizationId) {
        validateCombinations(request);
        AttemptEntity attempt = lockAttempt(attemptId, organizationId);
        if (!challenges.existsByIdAndType(attempt.getChallengeId(), ChallengeType.PRACTICAL)) {
            LOGGER.warn("AI_EVALUATION_NOT_PRACTICAL intentoId={}", attemptId);
            throw new AttemptResultConflictException(
                    "Attempt " + attemptId + " does not belong to a practical challenge");
        }
        if (!Objects.equals(attempt.getCourseId(), request.courseCohortId())
                || !Objects.equals(attempt.getStudentId(), request.learnerId())) {
            LOGGER.warn("AI_EVALUATION_CONTEXT_MISMATCH intentoId={}", attemptId);
            throw new AttemptResultConflictException(
                    "AI evaluation context does not match attempt " + attemptId);
        }

        Outcome dedupe = checkDuplicate(attemptId, request);
        if (dedupe != null) {
            return dedupe;
        }

        List<AttemptAiEvaluationEntity> existing = aiEvaluations.findByAttemptId(attemptId);
        boolean hadTerminal = existing.stream()
                .map(AttemptAiEvaluationEntity::getSourceEventType)
                .anyMatch(AiEvaluationStates::isTerminal);
        if (hadTerminal) {
            if (!AiEvaluationStates.isTerminal(request.sourceEventType())) {
                aiEvaluations.save(toEntity(attemptId, request));
                LOGGER.info("AI_EVALUATION_SUPERSEDED intentoId={} sourceEventId={}",
                        attemptId, request.sourceEventId());
                return Outcome.SUPERSEDED;
            }
            if (!sameEffectiveContent(existing, request)) {
                LOGGER.warn("AI_EVALUATION_TERMINAL_CONFLICT intentoId={} sourceEventId={}",
                        attemptId, request.sourceEventId());
                throw new AttemptResultConflictException(
                        "Attempt " + attemptId + " already has a terminal AI evaluation");
            }
            aiEvaluations.save(toEntity(attemptId, request));
            return Outcome.EFFECTIVE_DUPLICATE;
        }

        aiEvaluations.save(toEntity(attemptId, request));
        LOGGER.info("AI_EVALUATION_RECEIVED intentoId={} type={} sourceEventId={}",
                attemptId, request.sourceEventType(), request.sourceEventId());

        if (attempt.getStatus() == AttemptStatus.COMPLETED
                || attempt.getStatus() == AttemptStatus.FAILED) {
            if (Boolean.TRUE.equals(attempt.getAiEvaluationPending())) {
                attempt.setAiEvaluationPending(false);
                attempts.save(attempt);
            }
            return Outcome.LATE_REGISTERED;
        }
        if (finalizer.finalizePendingAttempt(attemptId)) {
            return Outcome.FINALIZED;
        }
        return Outcome.STORED;
    }

    private AttemptEntity lockAttempt(UUID attemptId, UUID organizationId) {
        AttemptEntity attempt = (organizationId == null ? attempts.findByIdForUpdate(attemptId)
                : attempts.findByIdAndOrganizationIdForUpdate(attemptId, organizationId))
                .orElseThrow(() -> {
                    LOGGER.warn("AI_EVALUATION_UNKNOWN_ATTEMPT intentoId={}", attemptId);
                    return new AttemptNotFoundException(attemptId);
                });
        if (organizationId != null && !organizationId.equals(attempt.getOrganizationId())) {
            throw new AttemptNotFoundException(attemptId);
        }
        return attempt;
    }

    private Outcome checkDuplicate(UUID attemptId, AiEvaluationRequest request) {
        return aiEvaluations.findById(request.sourceEventId()).map(stored -> {
            if (!attemptId.equals(stored.getAttemptId())
                    || !Objects.equals(request.sourceEventType(), stored.getSourceEventType())
                    || !Objects.equals(request.aiUsageScore(), stored.getScore())
                    || !Objects.equals(request.courseCohortId(), stored.getCourseCohortId())
                    || !Objects.equals(request.learnerId(), stored.getLearnerId())
                    || !Objects.equals(request.rubricVersionId(), stored.getRubricVersionId())) {
                LOGGER.warn("AI_EVALUATION_ID_REUSED intentoId={} sourceEventId={}",
                        attemptId, request.sourceEventId());
                throw new AttemptResultConflictException(
                        "AI evaluation identity reused with different content");
            }
            return Outcome.DUPLICATE;
        }).orElse(null);
    }

    private boolean sameEffectiveContent(List<AttemptAiEvaluationEntity> existing, AiEvaluationRequest request) {
        return existing.stream()
                .filter(row -> AiEvaluationStates.isTerminal(row.getSourceEventType()))
                .anyMatch(row -> Objects.equals(row.getSourceEventType(), request.sourceEventType())
                        && Objects.equals(row.getScore(), request.aiUsageScore())
                        && Objects.equals(row.getRubricVersionId(), request.rubricVersionId()));
    }

    private void validateCombinations(AiEvaluationRequest request) {
        if (!AiEvaluationStates.isKnown(request.sourceEventType())) {
            throw ValidationException.notAllowed("Unknown AI evaluation type: " + request.sourceEventType(),
                    "source_event_type", request.sourceEventType(), AiEvaluationStates.KNOWN);
        }
        boolean calculated = AiEvaluationStates.SCORE_CALCULATED.equals(request.sourceEventType());
        if (calculated && request.aiUsageScore() == null) {
            throw ValidationException.required("A calculated AI evaluation needs score_uso_ia", "score_uso_ia");
        }
        if (!calculated && request.aiUsageScore() != null) {
            throw ValidationException.requires("Only a calculated AI evaluation carries score_uso_ia",
                    "score_uso_ia", request.aiUsageScore(), "source_event_type");
        }
        if (!calculated && request.rubricVersionId() != null) {
            throw ValidationException.requires("Only a calculated AI evaluation carries rubric_version_id",
                    "rubric_version_id", request.rubricVersionId(), "source_event_type");
        }
        if (request.aiUsageScore() != null
                && (request.aiUsageScore() < 0 || request.aiUsageScore() > MAX_AI_SCORE)) {
            throw ValidationException.outOfRange("AI usage score must be within 0 and 100",
                    "score_uso_ia", request.aiUsageScore(), 0, MAX_AI_SCORE);
        }
    }

    private AttemptAiEvaluationEntity toEntity(UUID attemptId, AiEvaluationRequest request) {
        LocalDateTime now = LocalDateTime.now();
        return AttemptAiEvaluationEntity.builder()
                .sourceEventId(request.sourceEventId())
                .attemptId(attemptId)
                .sourceEventType(request.sourceEventType())
                .score(request.aiUsageScore())
                .rubricVersionId(request.rubricVersionId())
                .courseCohortId(request.courseCohortId())
                .learnerId(request.learnerId())
                .occurredAt(request.occurredAt() == null ? null : request.occurredAt().toLocalDateTime())
                .receivedAt(now)
                .reason(request.reason())
                .retryFrom(request.retryFrom() == null ? null : request.retryFrom().toLocalDateTime())
                .attemptCount(request.attemptCount())
                .build();
    }
}
