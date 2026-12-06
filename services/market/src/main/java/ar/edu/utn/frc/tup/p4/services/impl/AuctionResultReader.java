package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResultDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResultStepDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultState;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Builds the {@code result} block of the auction detail (US-8397 /
 * Task-11468) from the stored winner resolution and settlement steps, under
 * the visibility rules of decision D4: the winner sees the own outcome, final
 * amount, charge and delivery; a loser the own release, or the own charge when
 * the losing bids pay (DEC-048); course staff the winner, the final amount and
 * every step; any other student the state only.
 *
 * <p>It only reads, so repeated calls over the same data answer the same, and
 * it never exposes other bids, blind amounts, hold ids or event ids.</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionResultReader {

    /** Winner resolutions, one per auction. */
    private final AuctionWinnerResolutionRepository resolutions;

    /** Settlement steps of the auction. */
    private final AuctionSettlementStepRepository steps;

    /** Bids, to tell the viewer's own and the winner's student. */
    private final AuctionBidRepository bids;

    /**
     * Reads the result of one auction for one viewer.
     *
     * @param auction     stored auction
     * @param studentView {@code true} for an enrolled student, {@code false}
     *                    for course staff and ADMIN
     * @param userId      gateway identity of the caller
     * @return the visible result, {@code null} while the auction is in preparation
     */
    public AuctionResultDto read(AuctionEntity auction, boolean studentView, String userId) {
        Optional<AuctionResultState> state = AuctionResultState.from(auction.getStatus());
        if (state.isEmpty()) {
            return null;
        }
        if (!hasWinnerData(auction.getStatus())) {
            return AuctionResultDto.builder().state(state.get()).build();
        }
        return resolutions.findByOrganizationIdAndAuctionId(auction.getOrganizationId(), auction.getId())
                .map(resolution -> settled(state.get(), resolution, auction.isLosingBidsPay(), studentView,
                        userId))
                .orElseGet(() -> AuctionResultDto.builder().state(state.get()).build());
    }

    /**
     * Tells whether a winner can exist in the state: only the closing,
     * failed and complete ones ever resolve a winner.
     *
     * @param status lifecycle state
     * @return {@code true} when the winner resolution may exist
     */
    private static boolean hasWinnerData(AuctionStatus status) {
        return switch (status) {
            case EVALUATING_WINNER, CONFIRMING_LEDGER, CREDITING_ITEM, RELEASING_LOSERS, FAILED_SETTLEMENT,
                    CLOSED -> true;
            default -> false;
        };
    }

    /**
     * Builds the result of a resolved auction with the settlement facts the
     * viewer may see.
     *
     * @param state       public state of the auction
     * @param resolution  stored winner resolution
     * @param losingBidsPay whether the losers are charged instead of released
     * @param studentView whether the caller reads as a student
     * @param userId      gateway identity of the caller
     * @return the result, with the state only when the student has nothing to see
     */
    private AuctionResultDto settled(AuctionResultState state, AuctionWinnerResolutionEntity resolution,
            boolean losingBidsPay, boolean studentView, String userId) {
        UUID organizationId = resolution.getOrganizationId();
        UUID auctionId = resolution.getAuctionId();
        if (!studentView) {
            return AuctionResultDto.builder().state(state).winnerBidId(resolution.getWinningBidId())
                    .finalAmount(resolution.getTopAmount())
                    .winnerStudentId(bids.findById(resolution.getWinningBidId())
                            .filter(bid -> organizationId.equals(bid.getOrganizationId()))
                            .map(AuctionBidEntity::getStudentId).orElse(null))
                    .steps(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(organizationId, auctionId).stream()
                            .map(step -> new AuctionResultStepDto(step.getStepType(),
                                    AuctionResultStepStatus.from(step.getStatus()))).toList())
                    .build();
        }
        Optional<AuctionBidEntity> own = bids.findLatestBid(organizationId, auctionId, userId);
        if (own.isEmpty()) {
            return AuctionResultDto.builder().state(state).build();
        }
        List<AuctionSettlementStepEntity> stored = steps
                .findByOrganizationIdAndAuctionIdOrderByIdAsc(organizationId, auctionId);
        Long ownBid = own.get().getId();
        if (ownBid.equals(resolution.getWinningBidId())) {
            return AuctionResultDto.builder().state(state).outcome(AuctionResultOutcome.WON)
                    .finalAmount(resolution.getTopAmount())
                    .chargeStatus(statusOf(stored, AuctionSettlementStepType.LEDGER_CONFIRM, ownBid))
                    .deliveryStatus(statusOf(stored, AuctionSettlementStepType.ITEM_CREDIT, ownBid)).build();
        }
        // A cancellation registers a release even when the losing bids pay: the
        // coins being returned are what the loser must see, not the failed charge.
        boolean charged = losingBidsPay && !hasStep(stored, AuctionSettlementStepType.LOSER_RELEASE, ownBid);
        AuctionSettlementStepType loserStep = charged ? AuctionSettlementStepType.LOSER_CHARGE
                : AuctionSettlementStepType.LOSER_RELEASE;
        if (own.get().getStatus().isConfirmed() || hasStep(stored, loserStep, ownBid)) {
            AuctionResultStepStatus loserStatus = statusOf(stored, loserStep, ownBid);
            AuctionResultDto.AuctionResultDtoBuilder lost = AuctionResultDto.builder().state(state)
                    .outcome(AuctionResultOutcome.LOST);
            return (charged ? lost.chargeStatus(loserStatus) : lost.releaseStatus(loserStatus)).build();
        }
        return AuctionResultDto.builder().state(state).build();
    }

    /**
     * Tells whether a step of the bid is registered.
     *
     * @param stored registered steps of the auction
     * @param type   kind of step
     * @param bidId  bid the step settles
     * @return {@code true} when the step exists
     */
    private static boolean hasStep(List<AuctionSettlementStepEntity> stored, AuctionSettlementStepType type,
            Long bidId) {
        return stored.stream().anyMatch(step -> step.getStepType() == type && step.getBidId().equals(bidId));
    }

    /**
     * Finds the public status of one step of a bid; a step not registered
     * yet is still pending.
     *
     * @param stored registered steps of the auction
     * @param type   kind of step
     * @param bidId  bid the step settles
     * @return the public status of the step
     */
    private static AuctionResultStepStatus statusOf(List<AuctionSettlementStepEntity> stored,
            AuctionSettlementStepType type, Long bidId) {
        return stored.stream()
                .filter(step -> step.getStepType() == type && step.getBidId().equals(bidId))
                .findFirst()
                .map(step -> AuctionResultStepStatus.from(step.getStatus()))
                .orElse(AuctionResultStepStatus.PENDING);
    }
}
