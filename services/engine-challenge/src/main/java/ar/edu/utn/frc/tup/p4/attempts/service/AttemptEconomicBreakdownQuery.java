package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicAccountNowResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicCoinsResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicItemsResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicLivesResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.EconomicBreakdownSource;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.EconomicOutcomeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingAttemptEffect;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingEconomicOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;

/**
 * Resolves the authoritative economic breakdown of an attempt by querying
 * Accounting's read-only endpoint outside any database transaction.
 */
@RequiredArgsConstructor
public class AttemptEconomicBreakdownQuery {
    /** Diagnostic logger; never logs tokens. */
    private static final Logger LOGGER =
            LoggerFactory.getLogger(AttemptEconomicBreakdownQuery.class);
    /** Property enabling the Accounting economic-outcome read. */
    static final String ENABLED_PROPERTY = "app.accounting.economic-outcome.enabled";
    /** Settlement statuses that must carry an explicit result revision. */
    private static final Set<String> REVISION_REQUIRED_STATUSES =
            Set.of("SETTLED", "RECTIFIED", "REVERSED");

    /** Shared read authorization, version lookup, and visibility masking. */
    private final AttemptReadAccess readAccess;
    /** Applied academic grade revisions for current revision calculation. */
    private final AttemptGradeRevisionRepository revisions;
    /** Accounting economic-outcome client. */
    private final ObjectProvider<EconomicOutcomeClient> economicOutcomeClient;
    /** Per-attempt cache of raw Accounting economic-outcome snapshots. */
    private final EconomicOutcomeSnapshotCache snapshotCache;
    /** Configuration source for the feature flag. */
    private final Environment environment;

    /**
     * Queries the authoritative economic breakdown of one attempt.
     *
     * @param attemptId attempt identifier
     * @param callerId authenticated user identifier
     * @param callerOrganization organization of the caller
     * @param isStudent true when the caller has the STUDENT role
     * @param requiresCourseAccess whether course assignment is required
     * @return economic breakdown response
     */
    @SuppressWarnings("PMD.CommentSize")
    public AttemptEconomicBreakdownResponse query(
            UUID attemptId,
            UUID callerId,
            UUID callerOrganization,
            boolean isStudent,
            boolean requiresCourseAccess) {
        AttemptEntity attempt = readAccess.authorizedAttempt(
                attemptId, callerId, callerOrganization, isStudent, requiresCourseAccess);
        ChallengeVersionEntity version = readAccess.pinnedVersion(attempt);
        if (!isClosed(attempt) || (isStudent && readAccess.shouldMaskResults(attempt, version))) {
            return AttemptEconomicBreakdownResponse.pendingClosure(attemptId);
        }
        if (!environment.getProperty(ENABLED_PROPERTY, Boolean.class, false)) {
            return AttemptEconomicBreakdownResponse.disabled(attemptId);
        }
        int currentRevision = currentRevision(attemptId);
        EconomicOutcomeClient client = economicOutcomeClient.getIfAvailable();
        if (client == null) {
            LOGGER.warn("ACCOUNTING_ECONOMIC_OUTCOME_CLIENT_MISSING attemptId={}", attemptId);
            return AttemptEconomicBreakdownResponse.unavailable(attemptId, currentRevision);
        }
        Optional<AccountingEconomicOutcomeResponse> fetched = snapshotCache.getOrFetch(
                attemptId,
                () -> client.fetchEconomicOutcome(
                        attempt.getOrganizationId(),
                        attempt.getCourseId(),
                        attempt.getStudentId(),
                        attemptId));
        if (fetched.isEmpty()) {
            return AttemptEconomicBreakdownResponse.unavailable(attemptId, currentRevision);
        }
        boolean includeAccountNow = isStudent && Objects.equals(callerId, attempt.getStudentId());
        return validateAndMap(attempt, currentRevision, includeAccountNow, fetched.get());
    }

    private AttemptEconomicBreakdownResponse validateAndMap(
            AttemptEntity attempt,
            int currentRevision,
            boolean includeAccountNow,
            AccountingEconomicOutcomeResponse snapshot) {
        UUID attemptId = attempt.getId();
        if (!Objects.equals(snapshot.attemptId(), attemptId)
                || !Objects.equals(snapshot.studentId(), attempt.getStudentId())
                || !Objects.equals(snapshot.courseId(), attempt.getCourseId())) {
            LOGGER.error(
                    "ACCOUNTING_ECONOMIC_OUTCOME_MISMATCH attemptId={} reason=identity_mismatch",
                    attemptId);
            return AttemptEconomicBreakdownResponse.mismatch(attemptId, currentRevision);
        }
        Integer mappedRevision =
                AccountingRevisionCorrelation.toMotorAcademicRevision(snapshot.resultRevision());
        if (mappedRevision != null && mappedRevision > currentRevision) {
            LOGGER.error(
                    "ACCOUNTING_ECONOMIC_OUTCOME_MISMATCH attemptId={} accountingRevision={} motorRevision={}",
                    attemptId, mappedRevision, currentRevision);
            return AttemptEconomicBreakdownResponse.mismatch(attemptId, currentRevision);
        }
        AttemptEconomicAccountNowResponse accountNow =
                AttemptEconomicBlockMapper.mapAccountNow(snapshot.accountNow(), includeAccountNow);
        if (mappedRevision == null && requiresRevision(snapshot.settlementStatus())) {
            LOGGER.warn(
                    "ACCOUNTING_ECONOMIC_OUTCOME_REVISION_MISSING attemptId={} settlementStatus={}",
                    attemptId, snapshot.settlementStatus());
            return pendingBlocks(attemptId, null, snapshot, accountNow);
        }
        if (mappedRevision != null && mappedRevision < currentRevision) {
            return pendingBlocks(attemptId, mappedRevision, snapshot, accountNow);
        }
        AccountingAttemptEffect effect = snapshot.attemptEffect();
        return new AttemptEconomicBreakdownResponse(
                attemptId,
                EconomicBreakdownSource.ACCOUNTING,
                mappedRevision,
                snapshot.settlementStatus(),
                snapshot.reversed(),
                AttemptEconomicBlockMapper.mapLives(
                        attemptId, snapshot.outcomeVersion(), effect == null ? null : effect.lives()),
                AttemptEconomicBlockMapper.mapCoins(
                        attemptId, effect == null ? null : effect.coins()),
                AttemptEconomicBlockMapper.mapItems(
                        attemptId, effect == null ? null : effect.items()),
                accountNow);
    }

    private static boolean requiresRevision(String settlementStatus) {
        return settlementStatus != null && REVISION_REQUIRED_STATUSES.contains(settlementStatus);
    }

    private static AttemptEconomicBreakdownResponse pendingBlocks(
            UUID attemptId,
            Integer mappedRevision,
            AccountingEconomicOutcomeResponse snapshot,
            AttemptEconomicAccountNowResponse accountNow) {
        return new AttemptEconomicBreakdownResponse(
                attemptId,
                EconomicBreakdownSource.ACCOUNTING,
                mappedRevision,
                snapshot.settlementStatus(),
                snapshot.reversed(),
                AttemptEconomicLivesResponse.pending(),
                AttemptEconomicCoinsResponse.pending(),
                AttemptEconomicItemsResponse.pending(),
                accountNow);
    }

    private int currentRevision(UUID attemptId) {
        int appliedRevisions = (int) revisions
                .findByAttemptIdOrderBySourceRevisionAsc(attemptId).stream()
                .filter(row -> AttemptGradeRectification.APPLIED.equals(row.getApplicationStatus()))
                .count();
        return appliedRevisions + AccountingRevisionCorrelation.MOTOR_INITIAL_REVISION;
    }

    private static boolean isClosed(AttemptEntity attempt) {
        return attempt.getStatus() == AttemptStatus.COMPLETED
                || attempt.getStatus() == AttemptStatus.FAILED;
    }
}
