package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

/** Transactional draft creation and JSON Merge Patch edition (US-8394 T02). */
@Component
@RequiredArgsConstructor
public class AuctionDraftWriter {

    /** Body fields beside the launch fields that an edition accepts. */
    private static final Set<String> CONTROL_FIELDS = Set.of(AuctionVersionGuard.VERSION_FIELD,
            AuctionScheduleValidator.SCHEDULED_START_FIELD);

    /** Template and lot resolution inside the transaction. */
    private final AuctionLaunchValidator lots;
    /** Auction aggregate persistence. */
    private final AuctionRepository auctions;
    /** Direct-launch parser and rules. */
    private final AuctionLaunchService launchRules;
    /** Completeness and cohort window of scheduled auctions. */
    private final AuctionScheduleValidator scheduleRules;

    /**
     * Persists a draft from already validated, possibly incomplete parameters.
     * No opening window, bid or hold exists yet.
     * @param organizationId organization owning the draft
     * @param courseId target cohort
     * @param userId creator identity
     * @param request draft parameters with at least mode and lot
     * @return response mapped from the persisted draft
     */
    @Transactional
    public AuctionResponseDto create(UUID organizationId, String courseId, String userId,
                                      AuctionLaunchDto request) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(organizationId);
        auction.setCourseId(courseId);
        auction.setCreatedBy(userId);
        auction.setSourceOfferId(AuctionLotSource.ofNew(request.getLot(), request.getSourceOfferId()));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setItemSnapshot(lots.resolve(organizationId, courseId, request.getLot()));
        auction.revise(preparationOf(request));
        return AuctionResponseDto.from(auctions.saveAndFlush(auction));
    }

    /**
     * Runs every edition check that needs no remote call, in a short read-only
     * transaction, and tells whether the edition must fit the cohort window.
     * The caller resolves that cutoff from Cursos between this check and
     * {@link #update}, so no database connection waits on the remote call and
     * clients still see the request errors before any Cursos failure.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param patch merge patch with the mandatory {@code version}
     * @return true when the auction is scheduled and needs the cohort cutoff
     */
    @Transactional(readOnly = true)
    public boolean requiresCohortCutoff(UUID organizationId, String courseId, UUID auctionId, JsonNode patch) {
        return prepare(organizationId, courseId, auctionId, patch).scheduled();
    }

    /**
     * Applies a JSON Merge Patch to a draft or scheduled auction of the course.
     * Every check runs before the first change, so a rejection changes nothing.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param patch merge patch with the mandatory {@code version}
     * @param cohortCutoff cutoff resolved before the transaction for a
     *        scheduled auction, or null for a draft
     * @return response mapped from the updated auction
     */
    @Transactional
    public AuctionResponseDto update(UUID organizationId, String courseId, UUID auctionId, JsonNode patch,
                                     LocalDateTime cohortCutoff) {
        Edition edition = prepare(organizationId, courseId, auctionId, patch);
        AuctionEntity auction = edition.auction();
        if (edition.scheduled()) {
            scheduleRules.requireWindow(edition.start(), edition.values().getDurationMinutes(), cohortCutoff);
        }
        auction.revise(preparationOf(edition.values()));
        if (edition.lot() != null) {
            auction.setItemSnapshot(edition.lot());
            auction.setSourceOfferId(edition.sourceOfferId());
        }
        if (edition.scheduled() && !edition.start().equals(auction.getScheduledStartAt())) {
            auction.reschedule(edition.start());
        }
        try {
            return AuctionResponseDto.from(auctions.saveAndFlush(auction));
        } catch (OptimisticLockingFailureException concurrent) {
            throw AuctionVersionGuard.lostUpdate(concurrent);
        }
    }

    /**
     * Loads the auction and validates the edition in the order clients see,
     * up to the start of a scheduled auction; only the cohort cutoff is left.
     * Nothing is changed.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param patch merge patch with the mandatory {@code version}
     * @return the validated edition
     */
    private Edition prepare(UUID organizationId, String courseId, UUID auctionId, JsonNode patch) {
        long expectedVersion = AuctionVersionGuard.requireVersion(patch);
        launchRules.requireKnownFields(patch, CONTROL_FIELDS);
        AuctionEntity auction = auctions.findByOrganizationIdAndIdAndCourseId(organizationId, auctionId, courseId)
                .orElseThrow(() -> new AuctionNotFoundException("La subasta no existe en este curso."));
        AuctionVersionGuard.requireMatch(auction, expectedVersion);
        AuctionStatus status = auction.getStatus();
        if (status == null || !status.isBeforeOpening()) {
            throw new AuctionStateConflictException(status,
                    "Solo se puede editar una subasta en borrador o programada.");
        }
        LocalDateTime start = scheduledStart(auction, patch);
        ObjectNode fields = ((ObjectNode) patch.deepCopy()).without(CONTROL_FIELDS);
        JsonNode merged = AuctionDraftDocument.applyPatch(auction, fields);
        boolean scheduled = status == AuctionStatus.SCHEDULED;
        AuctionLaunchDto values = scheduled ? launchRules.parseComplete(merged) : launchRules.parsePartial(merged);
        boolean editsLot = fields.has(AuctionDraftDocument.LOT_FIELD);
        // The stored document has no root source: a root here is the client's.
        Long sourceOfferId = editsLot ? AuctionLotSource.of(values.getLot()) : auction.getSourceOfferId();
        AuctionLotSource.requireRootAgrees(values.getSourceOfferId(), sourceOfferId);
        AuctionLotSource.requireChangeAllowed(status, auction.getSourceOfferId(), sourceOfferId);
        AuctionItemSnapshot lot = null;
        if (editsLot && sourceOfferId != null && sourceOfferId.equals(auction.getSourceOfferId())) {
            // Same offer: rename the stored lot instead of copying the offer again.
            lot = lots.renameOfferLot(organizationId, courseId, auction.getItemSnapshot(), values.getLot(),
                    fields.get(AuctionDraftDocument.LOT_FIELD));
        } else if (editsLot) {
            // Limits apply to what the client sent, not to stored values.
            JsonNode sent = fields.path(AuctionDraftDocument.LOT_FIELD).get("configuration");
            lot = lots.resolve(organizationId, courseId, values.getLot(), sent);
        }
        if (scheduled) {
            scheduleRules.requireFutureStart(start, values.getDurationMinutes());
        }
        return new Edition(auction, start, values, lot, sourceOfferId, scheduled);
    }

    /**
     * Resolves the opening an edition leaves: only a scheduled auction accepts
     * {@code scheduled_start_at}, and it cannot be cleared.
     * @param auction loaded auction
     * @param patch merge patch
     * @return the opening after the patch, or null for a draft
     */
    private static LocalDateTime scheduledStart(AuctionEntity auction, JsonNode patch) {
        JsonNode start = patch.get(AuctionScheduleValidator.SCHEDULED_START_FIELD);
        if (start == null) {
            return auction.getScheduledStartAt();
        }
        if (auction.getStatus() != AuctionStatus.SCHEDULED) {
            throw new AuctionStateConflictException(auction.getStatus(), AuctionScheduleValidator.SCHEDULED_START_FIELD,
                    "Solo una subasta programada tiene fecha de inicio; programá el borrador para fijarla.");
        }
        return AuctionScheduleStart.parse(start);
    }

    private static AuctionEntity.Preparation preparationOf(AuctionLaunchDto values) {
        return new AuctionEntity.Preparation(values.getMode(), values.getDurationMinutes(),
                values.getFinalPhaseMinutes(), values.getMinIncrement(), values.getBaseAmount(),
                values.losingBidsPayOrDefault(), values.allowRebidAfterWithdrawalOrDefault());
    }

    /**
     * A validated edition waiting for the cohort window check.
     * @param auction loaded auction, still unchanged
     * @param start opening after the patch, or null for a draft
     * @param values launch parameters after the patch
     * @param lot newly resolved lot, or null when the patch keeps it
     * @param sourceOfferId offer the lot copies after the patch, or null
     * @param scheduled whether the auction is scheduled
     */
    private record Edition(AuctionEntity auction, LocalDateTime start, AuctionLaunchDto values,
                           AuctionItemSnapshot lot, Long sourceOfferId, boolean scheduled) {
    }
}
