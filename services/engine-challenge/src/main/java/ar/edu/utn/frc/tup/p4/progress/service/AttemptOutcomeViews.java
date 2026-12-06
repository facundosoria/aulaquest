package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRectificationSummaries;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationConfirmationResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationRejectionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Builds the Accounting, reversal and rectification outcomes attached to
 * attempt history items.
 * The batch reads keep one query per outcome table, and the newest row of each
 * attempt wins when an attempt collected more than one. */
@Service
public class AttemptOutcomeViews {
    /** Accounting rejections attached to attempt history items. */
    private final AttemptLiquidationRejectionRepository rejections;
    /** Accounting confirmations attached to attempt history items. */
    private final AttemptLiquidationConfirmationRepository confirmations;
    /** Staff-requested reversals attached to attempt history items. */
    private final AttemptReversalRepository reversals;
    /** Grade revisions whose applied tail summarizes a rectified result. */
    private final AttemptGradeRevisionRepository revisions;
    /** Parser for the stored invalid-fields payload. */
    private final ObjectMapper objectMapper;

    /** Creates the outcome view builder.
     * @param rejectionRepository Accounting rejection storage
     * @param confirmationRepository Accounting confirmation storage
     * @param reversalRepository reversal request storage
     * @param revisionRepository grade revision storage
     * @param jsonMapper parser for stored payloads
     */
    public AttemptOutcomeViews(
            AttemptLiquidationRejectionRepository rejectionRepository,
            AttemptLiquidationConfirmationRepository confirmationRepository,
            AttemptReversalRepository reversalRepository,
            AttemptGradeRevisionRepository revisionRepository,
            ObjectMapper jsonMapper) {
        rejections = rejectionRepository;
        confirmations = confirmationRepository;
        reversals = reversalRepository;
        revisions = revisionRepository;
        objectMapper = jsonMapper;
    }

    /** Builds the rejection view of a batch of attempts, keyed by attempt.
     * @param attemptIds attempts of the history page
     * @return newest rejection per attempt, absent when nothing was rejected
     */
    public Map<UUID, AttemptLiquidationRejectionResponse> rejectionViews(List<UUID> attemptIds) {
        Map<UUID, AttemptLiquidationRejectionEntity> latest = new HashMap<>();
        if (attemptIds.isEmpty()) {
            return Map.of();
        }
        for (AttemptLiquidationRejectionEntity rejection : rejections.findByAttemptIdIn(attemptIds)) {
            latest.merge(rejection.getAttemptId(), rejection, (current, candidate) -> newest(current, candidate));
        }
        Map<UUID, AttemptLiquidationRejectionResponse> views = new HashMap<>();
        latest.forEach((attemptId, rejection) -> views.put(attemptId, rejectionResponse(rejection)));
        return views;
    }

    /** Builds the confirmation view of a batch of attempts, keyed by attempt.
     * @param attemptIds attempts of the history page
     * @return newest confirmation per attempt, absent when nothing was settled
     */
    public Map<UUID, AttemptLiquidationConfirmationResponse> confirmationViews(List<UUID> attemptIds) {
        Map<UUID, AttemptLiquidationConfirmationEntity> latest = new HashMap<>();
        if (attemptIds.isEmpty()) {
            return Map.of();
        }
        for (AttemptLiquidationConfirmationEntity confirmation : confirmations.findByAttemptIdIn(attemptIds)) {
            latest.merge(confirmation.getAttemptId(), confirmation,
                    (current, candidate) -> newestConfirmation(current, candidate));
        }
        Map<UUID, AttemptLiquidationConfirmationResponse> views = new HashMap<>();
        latest.forEach((attemptId, confirmation) -> views.put(attemptId, confirmationResponse(confirmation)));
        return views;
    }

    /** Builds the reversal view of a batch of attempts, keyed by attempt.
     * @param attemptIds attempts of the history page
     * @return newest reversal per attempt, absent when the attempt was never reversed
     */
    public Map<UUID, AttemptReversalDetailResponse> reversalViews(List<UUID> attemptIds) {
        Map<UUID, AttemptReversalEntity> latest = new HashMap<>();
        if (attemptIds.isEmpty()) {
            return Map.of();
        }
        for (AttemptReversalEntity reversal : reversals.findByAttemptIdIn(attemptIds)) {
            latest.merge(reversal.getAttemptId(), reversal, (current, candidate) -> newestReversal(current, candidate));
        }
        Map<UUID, AttemptReversalDetailResponse> views = new HashMap<>();
        latest.forEach((attemptId, reversal) -> views.put(attemptId, AttemptReversalDetailResponse.from(reversal)));
        return views;
    }

    /** Builds the rectification summary of a batch of attempts, by attempt.
     * Mirrors the attempt result query: the result revision counts the
     * applied revisions after the first grade, exposes applied criteria and
     * reflects the latest received status.
     * @param attemptIds attempts of the history page
     * @return summary per attempt, absent when no revision was received
     */
    @Transactional(readOnly = true)
    public Map<UUID, AttemptRectificationSummaryResponse> rectificationViews(List<UUID> attemptIds) {
        if (attemptIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<AttemptGradeRevisionEntity>> byAttempt = revisions.findWithCriteriaByAttemptIdIn(attemptIds)
                .stream()
                .collect(Collectors.groupingBy(AttemptGradeRevisionEntity::getAttemptId));
        Map<UUID, AttemptRectificationSummaryResponse> views = new HashMap<>();
        byAttempt.forEach((attemptId, rows) -> {
            AttemptRectificationSummaryResponse summary = AttemptRectificationSummaries.summarize(rows);
            if (summary != null) {
                views.put(attemptId, summary);
            }
        });
        return views;
    }

    private AttemptLiquidationRejectionEntity newest(
            AttemptLiquidationRejectionEntity current, AttemptLiquidationRejectionEntity candidate) {
        if (current.getReceivedAt() == null) {
            return candidate;
        }
        if (candidate.getReceivedAt() == null) {
            return current;
        }
        return candidate.getReceivedAt().isAfter(current.getReceivedAt()) ? candidate : current;
    }

    private AttemptLiquidationConfirmationEntity newestConfirmation(
            AttemptLiquidationConfirmationEntity current, AttemptLiquidationConfirmationEntity candidate) {
        if (current.getReceivedAt() == null) {
            return candidate;
        }
        if (candidate.getReceivedAt() == null) {
            return current;
        }
        return candidate.getReceivedAt().isAfter(current.getReceivedAt()) ? candidate : current;
    }

    private AttemptReversalEntity newestReversal(
            AttemptReversalEntity current, AttemptReversalEntity candidate) {
        return requestedAt(candidate).isAfter(requestedAt(current)) ? candidate : current;
    }

    private Instant requestedAt(AttemptReversalEntity reversal) {
        return reversal.getRequestedAt() == null ? Instant.EPOCH : reversal.getRequestedAt();
    }

    private AttemptLiquidationRejectionResponse rejectionResponse(AttemptLiquidationRejectionEntity rejection) {
        if (rejection == null) {
            return null;
        }
        return new AttemptLiquidationRejectionResponse(
                rejection.getEventId(), rejection.getClosureEventId(), rejection.getReason(),
                invalidFields(rejection.getInvalidFields()), rejection.getReceivedAt());
    }

    private AttemptLiquidationConfirmationResponse confirmationResponse(
            AttemptLiquidationConfirmationEntity confirmation) {
        if (confirmation == null) {
            return null;
        }
        return new AttemptLiquidationConfirmationResponse(
                confirmation.getEventId(), confirmation.getClosureEventId(), confirmation.getReceivedAt());
    }

    // Null marks an absent invalidFields array, distinct from an empty list.
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    private List<String> invalidFields(String rawInvalidFields) {
        if (rawInvalidFields == null || rawInvalidFields.isBlank()) {
            return null;
        }
        try {
            JsonNode invalidFields = objectMapper.readTree(rawInvalidFields);
            if (!invalidFields.isArray()) {
                return null;
            }
            List<String> fields = new ArrayList<>();
            for (JsonNode field : invalidFields) {
                fields.add(field.asText());
            }
            return fields;
        } catch (JacksonException failure) {
            return null;
        }
    }
}
