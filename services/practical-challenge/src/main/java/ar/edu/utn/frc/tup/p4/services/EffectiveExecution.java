package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Chooses the execution a sandbox run id stands for when several executions of one attempt
 * share it (the same hand-over stored twice by a race). The result processor completes the
 * newest partial correction of the group and closes the older ones, so the newest finished
 * execution is the effective one. The order is the creation instant, then the execution id.
 */
@SuppressWarnings("PMD.CommentSize")
final class EffectiveExecution {

    /** Oldest first; a missing instant or id sorts before any real one. */
    private static final Comparator<ExecutionEntity> ORDER = Comparator
            .comparing(ExecutionEntity::getCreationDatetime, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(ExecutionEntity::getId, Comparator.nullsFirst(Comparator.naturalOrder()));

    private EffectiveExecution() {
    }

    /**
     * Picks the newest {@code DONE} execution of the attempt, else its oldest one.
     * @param candidates the executions that carry the run id
     * @param attemptId the attempt that owns the run, or null for the attempt of the oldest one
     * @return the effective execution, empty when no candidate belongs to the attempt
     */
    static Optional<ExecutionEntity> choose(List<ExecutionEntity> candidates, String attemptId) {
        String owner = attemptId != null ? attemptId : candidates.stream().min(ORDER)
                .map(execution -> execution.getAttempt().getId()).orElse(null);
        if (owner == null) {
            return Optional.empty();
        }
        List<ExecutionEntity> own = candidates.stream()
                .filter(candidate -> candidate.getAttempt().getId().equals(owner)).sorted(ORDER).toList();
        return own.stream().filter(candidate -> candidate.getStatus() == ExecutionStatus.DONE).max(ORDER)
                .or(() -> own.stream().findFirst());
    }
}
