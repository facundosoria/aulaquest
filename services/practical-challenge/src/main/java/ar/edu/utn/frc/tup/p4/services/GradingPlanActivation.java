package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanModeUnsupportedException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanSelectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

/**
 * Captures the original plan of a new attempt.
 *
 * <p>The subject is the data, not a configuration switch: a challenge whose selection points at an
 * active plan version owns its attempts with a plan, and any other challenge keeps the previous
 * behaviour. The pin is insert-only and immutable, exactly like the frozen attempt, so a later
 * authoring edit or activation never rewrites an attempt already opened.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class GradingPlanActivation {

    /** Internal codec, never a wire naming strategy. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Separate candidate and active pointers. */
    private final GradingPlanSelectionJpaRepository selections;
    /** Immutable plan content of the active pointer. */
    private final GradingPlanVersionJpaRepository versions;
    /** Insert-only original ownership. */
    private final EntityManager em;

    /**
     * Reads the active plan of a challenge, without creating or activating anything.
     * @param challengeId owning challenge
     * @return the active plan version, or empty when the challenge has none
     */
    @Transactional(readOnly = true)
    public Optional<UUID> activePlan(String challengeId) {
        return selections.findById(challengeId)
                .map(selection -> selection.getActiveVersionId());
    }

    /**
     * Inserts the original plan ownership of an already frozen attempt, in the attempt's own
     * creation transaction. A plan is only captured for an attempt whose Motor grading mode is
     * explicitly {@code AUTOMATIC}: every global plan publication carries the minimum fact, and the
     * Motor only honours it on that path, so an unknown, {@code MANUAL} or {@code MIXED} attempt
     * would announce a constraint the Motor never applies.
     * @param attempt inserted attempt
     * @return the pinned plan version
     * @throws GradingPlanModeUnsupportedException when the attempt is not explicitly automatically graded
     * @throws GradingPlanConflictException when the active plan does not belong to the attempt
     */
    @Transactional
    public UUID pin(AttemptEntity attempt) {
        String challengeId = attempt.getPracticalChallenge().getId();
        UUID planVersionId = activePlan(challengeId)
                .orElseThrow(() -> new GradingPlanConflictException("The challenge has no active grading plan"));
        var version = versions.findById(planVersionId)
                .filter(value -> challengeId.equals(value.getChallengeId()))
                .orElseThrow(() -> new GradingPlanConflictException("The active grading plan owner is invalid"));
        if (!"AUTOMATIC".equals(attempt.getGradingMode())) {
            throw new GradingPlanModeUnsupportedException();
        }
        var document = JSON.readValue(version.getDocumentContent(), GradingPlanDocument.class);
        if (document.language() == null || !document.language().name().equals(attempt.getFrozenLanguage())) {
            throw new GradingPlanConflictException("The active grading plan does not match the attempt language");
        }
        em.persist(new GradingPlanAttemptPinEntity(attempt.getId(), challengeId, planVersionId));
        return planVersionId;
    }
}
