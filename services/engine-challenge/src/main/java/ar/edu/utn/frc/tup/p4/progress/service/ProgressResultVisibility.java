package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.attempts.service.NodeParameterRules;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Applies the individual result embargo to every student progress read. */
@RequiredArgsConstructor
public class ProgressResultVisibility {
    /** Pinned academic versions, loaded together for a view. */
    private final ChallengeVersionRepository versions;
    /** Clock used for result embargoes. */
    private final Clock clock;

    /** Finds attempts whose academic outcomes must not be disclosed to a student.
     * @param attempts attempts being displayed or aggregated
     * @param student whether the requester has the student role
     * @return attempt identities whose results must be hidden
     */
    public Set<UUID> hiddenAttempts(List<AttemptEntity> attempts, boolean student) {
        if (!student) {
            return Set.of();
        }
        Map<UUID, ChallengeVersionEntity> pinned = versionsOf(attempts.stream()
                .filter(attempt -> attempt.getStatus() != AttemptStatus.PENDING_MANUAL).toList());
        return hiddenAttempts(attempts, pinned);
    }

    /** Loads one version batch for visibility and counted-score scales.
     * @param attempts displayed attempts
     * @return pinned versions by identity
     */
    public Map<UUID, ChallengeVersionEntity> versionsOf(List<AttemptEntity> attempts) {
        List<UUID> ids = attempts.stream().map(AttemptEntity::getChallengeVersionId)
                .filter(Objects::nonNull).distinct().toList();
        return ids.isEmpty() ? Map.of() : versions.findAllById(ids).stream()
                .collect(Collectors.toMap(ChallengeVersionEntity::getId, Function.identity()));
    }

    /** Uses versions already loaded for the whole view.
     * @param attempts displayed attempts
     * @param pinned pinned versions by identity
     * @return hidden attempt identities
     */
    public Set<UUID> hiddenAttempts(List<AttemptEntity> attempts, Map<UUID, ChallengeVersionEntity> pinned) {
        return attempts.stream().filter(attempt -> attempt.getStatus() == AttemptStatus.PENDING_MANUAL
                || NodeParameterRules.resultsHidden(attempt,
                        attempt.getChallengeVersionId() == null ? null : pinned.get(attempt.getChallengeVersionId()), clock))
                .map(AttemptEntity::getId).collect(Collectors.toSet());
    }
}
