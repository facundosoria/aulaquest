package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptXpPenaltySourceEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptXpPenaltySourceRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Freezes the facts the retry penalty of a new NORMAL attempt counts.
 * An unconfirmed life debit is left out, in the student's favour.
 */
@Component
public class XpPenaltySourceRecorder {
    /** Outcome of a completed attempt with a FAILED verdict. */
    private static final String FAILED = "FAILED";

    /** Frozen sources and the series queries. */
    private final AttemptXpPenaltySourceRepository sources;
    /** Confirmed life debits. */
    private final AttemptLiquidationConfirmationRepository confirmations;

    /** Creates the recorder.
     * @param sourceRepository frozen sources and series queries
     * @param confirmationRepository confirmed life debits
     */
    public XpPenaltySourceRecorder(AttemptXpPenaltySourceRepository sourceRepository,
            AttemptLiquidationConfirmationRepository confirmationRepository) {
        sources = sourceRepository;
        confirmations = confirmationRepository;
    }

    /** Stores the failures and recoveries that count against a just-saved attempt.
     * @param attempt attempt being opened, already persisted
     */
    public void freeze(AttemptEntity attempt) {
        List<AttemptEntity> failures = sources.findSeriesFailures(attempt.getOrganizationId(),
                attempt.getStudentId(), attempt.getChallengeId(), attempt.getCourseId(), attempt.getId());
        if (failures.isEmpty()) {
            return;
        }
        List<UUID> failureIds = failures.stream().map(AttemptEntity::getId).toList();
        Set<UUID> lifeLosses = new HashSet<>(confirmations.findConfirmedLifeLosses(failureIds));
        List<AttemptXpPenaltySourceEntity> rows = new ArrayList<>();
        for (int i = 0; i < failures.size(); i++) {
            AttemptEntity failure = failures.get(i);
            rows.add(new AttemptXpPenaltySourceEntity(UUID.randomUUID(), attempt.getId(),
                    AttemptXpPenaltySourceEntity.FAILED_ATTEMPT, failure.getId(), outcome(failure),
                    lifeLosses.contains(failure.getId()), null, i + 1));
        }
        // One recovery per depletion, so a recovery never counts twice.
        Set<UUID> resolved = new HashSet<>();
        int position = 0;
        for (AttemptEntity recovery : sources.findSeriesRecoveries(attempt.getOrganizationId(),
                attempt.getStudentId(), attempt.getCourseId(), failureIds)) {
            if (resolved.add(recovery.getDepletionId())) {
                position++;
                rows.add(new AttemptXpPenaltySourceEntity(UUID.randomUUID(), attempt.getId(),
                        AttemptXpPenaltySourceEntity.RECOVERY, recovery.getId(), null, null,
                        recovery.getDepletionId(), position));
            }
        }
        sources.saveAll(rows);
    }

    private static String outcome(AttemptEntity failure) {
        return failure.getStatus() == AttemptStatus.COMPLETED ? FAILED : failure.getClosureReason();
    }
}
