package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionBidReleaser;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional scheduling, opening now and cancellation of unopened auctions
 * (US-8394 T02; audit F1-001 / F1-002).
 */
@Component
@RequiredArgsConstructor
public class AuctionLifecycleWriter {

    /** Body fields a scheduling accepts. */
    private static final Set<String> SCHEDULE_FIELDS = Set.of(AuctionVersionGuard.VERSION_FIELD,
            AuctionScheduleValidator.SCHEDULED_START_FIELD);
    /** Body fields a cancellation accepts. */
    private static final Set<String> CANCEL_FIELDS = Set.of(AuctionVersionGuard.VERSION_FIELD);

    /**
     * Settling states only the cohort archive may cancel (GitHub #357, Task
     * #14266): the staff endpoint releases no settlement hold, so it keeps
     * refusing them.
     */
    private static final Set<AuctionStatus> ARCHIVE_ONLY_CANCELLATION = EnumSet.of(AuctionStatus.EVALUATING_WINNER,
            AuctionStatus.CONFIRMING_LEDGER, AuctionStatus.FAILED_SETTLEMENT);
    /** Body fields a manual close accepts. */
    static final Set<String> CLOSE_FIELDS = Set.of(AuctionVersionGuard.VERSION_FIELD);
    /** Body fields opening a draft now accepts. */
    private static final Set<String> OPEN_FIELDS = Set.of(AuctionVersionGuard.VERSION_FIELD);

    /** Auction aggregate persistence. */
    private final AuctionRepository auctions;
    /** Active base templates only, checked before opening a draft. */
    private final BaseTemplateRepository templates;
    /** Completeness and cohort window of scheduled auctions. */
    private final AuctionScheduleValidator scheduleRules;
    /** One release per bidder when an open auction is cancelled. */
    private final AuctionBidReleaser releaser;
    /** Announces the cancellation of an opened auction (US-8395 / Task-11471). */
    private final AuctionNoticePublisher notices;
    /** Gate for TTL boosts in drafts saved before it (#254). */
    private final TtlBoostPolicy ttlBoostPolicy;
    /** Gate for AI credits. */
    private final AiCreditsPolicy aiCreditsPolicy;

    /**
     * Runs every scheduling check that needs no remote call, in a short
     * read-only transaction. The caller resolves the cohort cutoff from Cursos
     * between this check and {@link #schedule}, so no database connection
     * waits on the remote call and clients still see the request errors
     * before any Cursos failure.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param body {@code scheduled_start_at} and the mandatory {@code version}
     */
    @Transactional(readOnly = true)
    public void checkSchedule(UUID organizationId, String courseId, UUID auctionId, JsonNode body) {
        prepareSchedule(organizationId, courseId, auctionId, body);
    }

    /**
     * Schedules a complete draft. Every check runs before the first change,
     * so a rejection changes nothing.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param body {@code scheduled_start_at} and the mandatory {@code version}
     * @param cohortCutoff cohort cutoff resolved before the transaction
     * @return response mapped from the scheduled auction
     */
    @Transactional
    public AuctionResponseDto schedule(UUID organizationId, String courseId, UUID auctionId, JsonNode body,
                                       LocalDateTime cohortCutoff) {
        Scheduling scheduling = prepareSchedule(organizationId, courseId, auctionId, body);
        AuctionEntity auction = scheduling.auction();
        scheduleRules.requireWindow(scheduling.start(), auction.getDurationMinutes(), cohortCutoff);
        auction.schedule(scheduling.start());
        return save(auction);
    }

    /**
     * Runs every check of opening a draft now that needs no remote call, in a
     * short read-only transaction, like {@link #checkSchedule}: the caller
     * resolves the cohort cutoff between this check and {@link #open}.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param body the mandatory {@code version}
     */
    @Transactional(readOnly = true)
    public void checkOpen(UUID organizationId, String courseId, UUID auctionId, JsonNode body) {
        prepareOpen(organizationId, courseId, auctionId, body);
    }

    /**
     * Opens a complete draft now (audit F1-001 / F1-002). {@code starts_at}
     * is the opening moment and {@code ends_at} adds the full duration; the
     * item snapshot freezes as the auction leaves the draft. Every check runs
     * before the first change, so a rejection changes nothing.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param body the mandatory {@code version}
     * @param cohortCutoff cohort cutoff resolved before the transaction
     * @return response mapped from the opened auction
     */
    @Transactional
    public AuctionResponseDto open(UUID organizationId, String courseId, UUID auctionId, JsonNode body,
                                   LocalDateTime cohortCutoff) {
        AuctionEntity auction = prepareOpen(organizationId, courseId, auctionId, body);
        LocalDateTime now = scheduleRules.requireOpenWindow(auction.getDurationMinutes(), cohortCutoff);
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(now);
        auction.setEndsAt(now.plusMinutes(auction.getDurationMinutes()));
        AuctionEntity opened = flush(auction);
        notices.opened(opened);
        return AuctionResponseDto.from(opened);
    }

    /**
     * Cancels a draft, scheduled or open auction, keeping its row. Cancelling
     * an open auction asks one {@code AUCTION_CANCELLED} release per bidder
     * (DEC-014, US-8398 T01) after the version-checked flush, in this same
     * transaction: a lost update or a repeated cancellation writes no release.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param body the mandatory {@code version}
     * @return response mapped from the cancelled auction
     */
    @Transactional
    public AuctionResponseDto cancel(UUID organizationId, String courseId, UUID auctionId, JsonNode body) {
        long expectedVersion = AuctionVersionGuard.requireVersion(body);
        requireOnly(body, CANCEL_FIELDS);
        AuctionEntity auction = load(organizationId, courseId, auctionId, expectedVersion);
        AuctionStatus status = auction.getStatus();
        if (status == null || !status.canTransitionTo(AuctionStatus.CANCELLED)
                || ARCHIVE_ONLY_CANCELLATION.contains(status)) {
            throw new AuctionStateConflictException(status,
                    "Solo se puede cancelar una subasta en borrador, programada o abierta.");
        }
        auction.transitionTo(AuctionStatus.CANCELLED);
        AuctionEntity cancelled = flush(auction);
        if (status == AuctionStatus.OPEN) {
            releaser.releaseBidHolds(cancelled, BankHoldReleaseReason.AUCTION_CANCELLED);
        }
        notices.cancelled(cancelled, AuctionCancelCause.STAFF);
        return AuctionResponseDto.from(cancelled);
    }

    /**
     * Loads the draft and validates the scheduling in the order clients see,
     * up to a strictly future start; only the cohort cutoff is left. Nothing
     * is changed.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param body {@code scheduled_start_at} and the mandatory {@code version}
     * @return the validated scheduling
     */
    private Scheduling prepareSchedule(UUID organizationId, String courseId, UUID auctionId, JsonNode body) {
        long expectedVersion = AuctionVersionGuard.requireVersion(body);
        requireOnly(body, SCHEDULE_FIELDS);
        LocalDateTime start = AuctionScheduleStart.parse(body.get(AuctionScheduleValidator.SCHEDULED_START_FIELD));
        AuctionEntity auction = load(organizationId, courseId, auctionId, expectedVersion);
        if (auction.getStatus() != AuctionStatus.DRAFT) {
            throw new AuctionStateConflictException(auction.getStatus(), "Solo se puede programar un borrador.");
        }
        // Parses the draft as a launch, so it also rejects losing_bids_pay
        // while its flag is off (LosingBidsPayPolicy).
        scheduleRules.requireComplete(auction);
        if (auction.getItemSnapshot() != null) {
            ttlBoostPolicy.requireAuctionable(auction.getItemSnapshot().getItemType(),
                    auction.getItemSnapshot().getBoostMode());
            if (aiCreditsPolicy != null) {
                aiCreditsPolicy.requireAuctionable(auction.getItemSnapshot().getItemType());
            }
        }
        scheduleRules.requireFutureStart(start, auction.getDurationMinutes());
        return new Scheduling(auction, start);
    }

    /**
     * Loads the draft and validates opening it now in the order clients see:
     * body, existence and version, state, completeness, auctionable boost and
     * an active base template. Only the cohort window is left. Nothing is
     * changed.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param body the mandatory {@code version}
     * @return the validated draft, still unchanged
     */
    private AuctionEntity prepareOpen(UUID organizationId, String courseId, UUID auctionId, JsonNode body) {
        long expectedVersion = AuctionVersionGuard.requireVersion(body);
        requireOnly(body, OPEN_FIELDS);
        AuctionEntity auction = load(organizationId, courseId, auctionId, expectedVersion);
        if (auction.getStatus() != AuctionStatus.DRAFT) {
            throw new AuctionStateConflictException(auction.getStatus(), "Solo se puede abrir ahora un borrador.");
        }
        // Parses the draft as a launch, so it also rejects losing_bids_pay
        // while its flag is off (LosingBidsPayPolicy).
        scheduleRules.requireComplete(auction);
        AuctionItemSnapshot snapshot = auction.getItemSnapshot();
        ttlBoostPolicy.requireAuctionable(snapshot.getItemType(), snapshot.getBoostMode());
        if (aiCreditsPolicy != null) {
            aiCreditsPolicy.requireAuctionable(snapshot.getItemType());
        }
        if (templates.findByTemplateIdAndActiveTrueAndDeletedFalse(snapshot.getTemplateId()).isEmpty()) {
            throw new InvalidRequestException("lot.template_id", "La plantilla base del lote no está activa.",
                    MarketErrorCode.MARKET_TEMPLATE_NOT_FOUND, Map.of());
        }
        return auction;
    }

    private AuctionEntity load(UUID organizationId, String courseId, UUID auctionId, long expectedVersion) {
        AuctionEntity auction = auctions.findByOrganizationIdAndIdAndCourseId(organizationId, auctionId, courseId)
                .orElseThrow(() -> new AuctionNotFoundException("La subasta no existe en este curso."));
        AuctionVersionGuard.requireMatch(auction, expectedVersion);
        return auction;
    }

    private AuctionResponseDto save(AuctionEntity auction) {
        return AuctionResponseDto.from(flush(auction));
    }

    private AuctionEntity flush(AuctionEntity auction) {
        try {
            return auctions.saveAndFlush(auction);
        } catch (OptimisticLockingFailureException concurrent) {
            throw AuctionVersionGuard.lostUpdate(concurrent);
        }
    }

    static void requireOnly(JsonNode body, Set<String> accepted) {
        for (String field : body.propertyNames()) {
            if (!accepted.contains(field)) {
                throw new InvalidRequestException(field, "El campo no es válido para esta operación.",
                        MarketErrorCode.VALIDATION_INVALID_VALUE, Map.of());
            }
        }
    }

    /**
     * A validated scheduling waiting for the cohort window check.
     * @param auction loaded draft, still unchanged
     * @param start requested opening
     */
    private record Scheduling(AuctionEntity auction, LocalDateTime start) {
    }
}
