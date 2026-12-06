package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;

/**
 * Rules a scheduled auction must keep (US-8394 T02): complete under the
 * direct-launch rules, a strictly future start, and the whole auction,
 * {@code scheduled_start_at + duration_minutes}, inside the cohort.
 */
@Component
public class AuctionScheduleValidator {

    /** Wire key of the scheduled opening time. */
    public static final String SCHEDULED_START_FIELD = "scheduled_start_at";
    /** Wire key of the requested duration. */
    private static final String DURATION_FIELD = "duration_minutes";

    /** Direct-launch parser and rules. */
    private final AuctionLaunchService launchRules;
    /** Cohort cutoff, resolved fail closed. */
    private final CohortCutoffResolver cutoffs;
    /** Application time source. */
    private final Clock clock;
    /** Hold TTL policy and launch validator. */
    private final AuctionHoldTtlPolicy holdTtlPolicy;

    /**
     * Creates the validator with all dependencies.
     * @param launchService direct-launch parser and rules
     * @param cutoffResolver cohort cutoff source
     * @param appClock application clock
     * @param ttlPolicy hold TTL policy
     */
    public AuctionScheduleValidator(AuctionLaunchService launchService, CohortCutoffResolver cutoffResolver,
                                    Clock appClock, AuctionHoldTtlPolicy ttlPolicy) {
        this.launchRules = launchService;
        this.cutoffs = cutoffResolver;
        this.clock = appClock;
        this.holdTtlPolicy = ttlPolicy;
    }

    /**
     * Requires the auction to satisfy every direct-launch rule, so it can be
     * scheduled or stay scheduled.
     * @param auction prepared auction
     * @return the auction's complete launch parameters
     */
    public AuctionLaunchDto requireComplete(AuctionEntity auction) {
        return launchRules.parseComplete(AuctionDraftDocument.of(auction));
    }

    /**
     * Resolves the current cohort cutoff from Cursos. It is a remote call, so
     * callers resolve it before opening the write transaction, never inside it.
     * @param courseId course of the auction (the cohort id)
     * @return exclusive cutoff in the application clock's zone
     */
    public LocalDateTime resolveCutoff(String courseId) {
        return cutoffs.currentCutoff(courseId);
    }

    /**
     * Requires every window rule that needs no cohort cutoff: an informed
     * start and duration, and a strictly future start.
     * @param scheduledStartAt scheduled opening time
     * @param durationMinutes requested duration
     */
    public void requireFutureStart(LocalDateTime scheduledStartAt, Integer durationMinutes) {
        if (scheduledStartAt == null) {
            throw invalid(SCHEDULED_START_FIELD, MarketErrorCode.VALIDATION_REQUIRED, Map.of());
        }
        if (durationMinutes == null) {
            throw invalid(DURATION_FIELD, MarketErrorCode.VALIDATION_REQUIRED, Map.of());
        }
        if (!scheduledStartAt.isAfter(LocalDateTime.now(clock))) {
            throw invalid(SCHEDULED_START_FIELD, MarketErrorCode.MARKET_AUCTION_START_NOT_IN_FUTURE, Map.of());
        }
    }

    /**
     * Requires a strictly future start, an end not after the cohort cutoff, and
     * a required hold TTL not exceeding the maximum hold TTL.
     * @param scheduledStartAt scheduled opening time
     * @param durationMinutes requested duration
     * @param cutoff cohort cutoff already resolved with {@link #resolveCutoff(String)}
     */
    public void requireWindow(LocalDateTime scheduledStartAt, Integer durationMinutes, LocalDateTime cutoff) {
        requireFutureStart(scheduledStartAt, durationMinutes);
        Objects.requireNonNull(cutoff, "The cohort cutoff must be resolved before the write transaction");
        LocalDateTime endsAt = scheduledStartAt.plusMinutes(durationMinutes);
        if (endsAt.isAfter(cutoff)) {
            throw invalid(SCHEDULED_START_FIELD, MarketErrorCode.MARKET_AUCTION_ENDS_AFTER_COHORT,
                    Map.of("cutoff", cutoff.toString()));
        }
        holdTtlPolicy.requireDurationWithinMax(durationMinutes, DURATION_FIELD);
    }

    /**
     * Requires an auction opened now to end, after its full duration, not
     * after the cohort cutoff, and a required hold TTL not exceeding the
     * maximum hold TTL, the same window the opening sweep enforces.
     * @param durationMinutes requested duration
     * @param cutoff cohort cutoff already resolved with {@link #resolveCutoff(String)}
     * @return the opening instant the window was checked from
     */
    public LocalDateTime requireOpenWindow(Integer durationMinutes, LocalDateTime cutoff) {
        if (durationMinutes == null) {
            throw invalid(DURATION_FIELD, MarketErrorCode.VALIDATION_REQUIRED, Map.of());
        }
        Objects.requireNonNull(cutoff, "The cohort cutoff must be resolved before the write transaction");
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime endsAt = now.plusMinutes(durationMinutes);
        if (endsAt.isAfter(cutoff)) {
            throw new InvalidRequestException(DURATION_FIELD,
                    "La subasta abierta ahora debe terminar antes del cierre de la cohorte.",
                    MarketErrorCode.MARKET_AUCTION_ENDS_AFTER_COHORT, Map.of("cutoff", cutoff.toString()));
        }
        holdTtlPolicy.requireDurationWithinMax(durationMinutes, DURATION_FIELD);
        return now;
    }

    private static InvalidRequestException invalid(String field, MarketErrorCode code, Map<String, Object> params) {
        return new InvalidRequestException(field,
                "La subasta programada debe empezar en el futuro y terminar antes del cierre de la cohorte.",
                code, params);
    }
}
