package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;

/** Reads organization-scoped candidates for each expiration phase. */
final class AttemptExpirationCandidates {

    /** Attempt query source. */
    private final AttemptRepository attempts;
    /** Clock used to compute every phase cutoff. */
    private final Clock clock;
    /** Age that makes a synchronous opening stale. */
    private final Duration provisioningTimeout;
    /** Whether manual grading expiration is enabled. */
    private final boolean manualExpirationEnabled;
    /** Round-robin start prevents one organization from consuming every batch. */
    private int nextOrganization;
    /** Last selected identity per organization, including the legacy unscoped scan. */
    private final Map<UUID, UUID> provisioningCursors = new HashMap<>();

    /** Batch bound for stale synchronous openings. */
    private final int provisioningBatch;
    /** Live expiration configuration source for dynamic parameter reads. */
    private final AttemptExpirationProperties config;

    /** Candidate with the organization cutoff its transition revalidates.
     * @param value attempt or identity the phase must process
     * @param cutoff organization-specific cutoff the transition revalidates
     * @param <T> candidate type
     */
    record Candidate<T>(T value, LocalDateTime cutoff) {
    }

    /** Candidates of one phase.
     * @param <T> candidate type
     * @param candidates attempts or identities the phase must process
     */
    record Phase<T>(List<Candidate<T>> candidates) {

        /** Empty phase used when a setting disables the phase.
         * @param <T> candidate type
         * @return phase with no candidates
         */
        static <T> Phase<T> empty() {
            return new Phase<>(List.of());
        }
    }

    /** Creates the candidate reader.
     * @param attemptRepository attempt query source
     * @param timeSource clock used for the cutoffs
     * @param properties configured deadlines and switches
     * @param batchSize stale-opening batch bound
     */
    AttemptExpirationCandidates(AttemptRepository attemptRepository, Clock timeSource,
            AttemptExpirationProperties properties, int batchSize) {
        attempts = attemptRepository;
        clock = timeSource;
        config = Objects.requireNonNull(properties, "properties");
        provisioningTimeout = config.getSyncProvisioningTimeout();
        manualExpirationEnabled = config.isManualExpirationEnabled();
        provisioningBatch = batchSize;
    }

    /** Overdue submissions of one content type, read with that organization's deadline.
     * @param type content type that selects the deadline
     * @return overdue submissions and their respective cutoffs
     */
    Phase<AttemptEntity> overdueCorrections(ChallengeType type) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Candidate<AttemptEntity>> candidates = new ArrayList<>();
        List<UUID> organizationIds = organizations();
        if (organizationIds.isEmpty()) {
            Duration deadline = type == ChallengeType.PRACTICAL
                    ? config.getPracticalDeadline() : config.getTheoreticalDeadline();
            LocalDateTime cutoff = now.minus(deadline);
            attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, cutoff, type)
                    .forEach(attempt -> candidates.add(new Candidate<>(attempt, cutoff)));
            return new Phase<>(List.copyOf(candidates));
        }
        for (UUID organizationId : organizationIds) {
            Duration deadline = type == ChallengeType.PRACTICAL
                    ? config.getPracticalDeadline(organizationId)
                    : config.getTheoreticalDeadline(organizationId);
            LocalDateTime cutoff = now.minus(deadline);
            attempts.findOverdueByChallengeTypeForOrganization(
                    organizationId, AttemptStatus.SUBMITTED, cutoff, type)
                    .forEach(attempt -> candidates.add(new Candidate<>(attempt, cutoff)));
        }
        return new Phase<>(List.copyOf(candidates));
    }

    /** Late attempts still open past their organization's inactivity threshold.
     * @return overdue late attempts and their respective cutoffs
     */
    Phase<AttemptEntity> abandonedLate() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Candidate<AttemptEntity>> candidates = new ArrayList<>();
        List<UUID> organizationIds = organizations();
        if (organizationIds.isEmpty()) {
            LocalDateTime cutoff = now.minus(config.getAbandonedDeadline());
            attempts.findAbandonedLateAttempts(AttemptStatus.STARTED, cutoff)
                    .forEach(attempt -> candidates.add(new Candidate<>(attempt, cutoff)));
            return new Phase<>(List.copyOf(candidates));
        }
        for (UUID organizationId : organizationIds) {
            LocalDateTime cutoff = now.minus(config.getAbandonedDeadline(organizationId));
            attempts.findAbandonedLateAttemptsForOrganization(
                    organizationId, AttemptStatus.STARTED, cutoff)
                    .forEach(attempt -> candidates.add(new Candidate<>(attempt, cutoff)));
        }
        return new Phase<>(List.copyOf(candidates));
    }

    /** Synchronous openings that never activated past the provisioning age.
     * @return stale opening identities and the shared operational cutoff
     */
    Phase<UUID> staleProvisioning() {
        if (provisioningTimeout == null || provisioningTimeout.isZero() || provisioningTimeout.isNegative()) {
            return Phase.empty();
        }
        LocalDateTime cutoff = LocalDateTime.now(clock).minus(provisioningTimeout);
        List<Candidate<UUID>> candidates = new ArrayList<>();
        List<UUID> organizationIds = organizations();
        if (organizationIds.isEmpty()) {
            List<UUID> page = attempts.findStaleSyncProvisioningAttempts(
                    AttemptStatus.PROVISIONING, cutoff, provisioningCursors.get(null), PageRequest.of(0, provisioningBatch));
            provisioningCursors.put(null, page.size() == provisioningBatch ? page.getLast() : null);
            page.forEach(attemptId -> candidates.add(new Candidate<>(attemptId, cutoff)));
            return new Phase<>(List.copyOf(candidates));
        }
        int first = Math.floorMod(nextOrganization, organizationIds.size());
        nextOrganization = (first + 1) % organizationIds.size();
        for (int index = 0; index < organizationIds.size(); index++) {
            UUID organizationId = organizationIds.get((first + index) % organizationIds.size());
            int remaining = provisioningBatch - candidates.size();
            if (remaining <= 0) {
                break;
            }
            List<UUID> page = attempts.findStaleSyncProvisioningAttemptsForOrganization(
                    organizationId, AttemptStatus.PROVISIONING, cutoff,
                    provisioningCursors.get(organizationId), PageRequest.of(0, remaining));
            provisioningCursors.put(organizationId, page.size() == remaining ? page.getLast() : null);
            page.forEach(attemptId -> candidates.add(new Candidate<>(attemptId, cutoff)));
        }
        return new Phase<>(List.copyOf(candidates));
    }

    /** Attempts awaiting an instructor past their organization's manual deadline.
     * @return overdue manual attempts and their respective cutoffs
     */
    Phase<AttemptEntity> pendingManual() {
        if (!manualExpirationEnabled) {
            return Phase.empty();
        }
        LocalDateTime now = LocalDateTime.now(clock);
        List<Candidate<AttemptEntity>> candidates = new ArrayList<>();
        List<UUID> organizationIds = organizations();
        if (organizationIds.isEmpty()) {
            LocalDateTime cutoff = now.minus(config.getManualDeadline());
            attempts.findOverduePendingManualAttempts(AttemptStatus.PENDING_MANUAL, cutoff)
                    .forEach(attempt -> candidates.add(new Candidate<>(attempt, cutoff)));
            return new Phase<>(List.copyOf(candidates));
        }
        for (UUID organizationId : organizationIds) {
            LocalDateTime cutoff = now.minus(config.getManualDeadline(organizationId));
            attempts.findOverduePendingManualAttemptsForOrganization(
                    organizationId, AttemptStatus.PENDING_MANUAL, cutoff)
                    .forEach(attempt -> candidates.add(new Candidate<>(attempt, cutoff)));
        }
        return new Phase<>(List.copyOf(candidates));
    }

    /** Attempts that reached their active time limit.
     * @return expired attempts and current timestamp
     */
    Phase<AttemptEntity> activeExpired() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Candidate<AttemptEntity>> candidates = new ArrayList<>();
        List<UUID> organizationIds = organizations();
        if (organizationIds.isEmpty()) {
            attempts.findActiveExpiredAttempts(AttemptStatus.STARTED, now)
                    .forEach(attempt -> candidates.add(new Candidate<>(attempt, now)));
            return new Phase<>(List.copyOf(candidates));
        }
        for (UUID organizationId : organizationIds) {
            attempts.findActiveExpiredAttemptsForOrganization(organizationId, AttemptStatus.STARTED, now)
                    .forEach(attempt -> candidates.add(new Candidate<>(attempt, now)));
        }
        return new Phase<>(List.copyOf(candidates));
    }

    private List<UUID> organizations() {
        List<UUID> organizationIds = attempts.findDistinctAttemptOrganizationIds();
        return organizationIds == null ? List.of() : organizationIds;
    }
}
