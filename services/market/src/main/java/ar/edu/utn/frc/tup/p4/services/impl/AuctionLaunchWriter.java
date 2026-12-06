package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

/** Single database transaction for opening an auction from a direct lot. */
@Service
@RequiredArgsConstructor
public class AuctionLaunchWriter {

    /** Template and lot resolution inside the transaction. */
    private final AuctionLaunchValidator validator;
    /** Auction aggregate persistence. */
    private final AuctionRepository auctions;
    /** One instant for the whole opening window. */
    private final Clock clock;
    /** Records the AUCTION_OPENED notice with the launch (US-8395 / Task-11471). */
    private final AuctionNoticePublisher notices;

    /**
     * Opens and flushes the aggregate after remote gates have succeeded.
     * @param organizationId organization owning the auction
     * @param courseId cohort owning the auction
     * @param userId creator identity
     * @param request validated launch parameters
     * @return response mapped from the persisted aggregate
     */
    @Transactional
    public AuctionResponseDto create(UUID organizationId, String courseId, String userId,
                                      AuctionLaunchDto request) {
        LocalDateTime now = LocalDateTime.now(clock);
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(organizationId);
        auction.setCourseId(courseId);
        auction.setCreatedBy(userId);
        auction.setSourceOfferId(AuctionLotSource.ofNew(request.getLot(), request.getSourceOfferId()));
        auction.setItemSnapshot(validator.resolve(organizationId, courseId, request.getLot()));
        auction.setMode(request.getMode());
        auction.setStatus(AuctionStatus.OPEN);
        auction.setStartsAt(now);
        auction.setEndsAt(now.plusMinutes(request.getDurationMinutes()));
        auction.setDurationMinutes(request.getDurationMinutes());
        auction.setFinalPhaseMinutes(request.getFinalPhaseMinutes());
        auction.setMinIncrement(request.getMinIncrement());
        auction.setBaseAmount(request.getBaseAmount());
        auction.setLosingBidsPay(request.losingBidsPayOrDefault());
        auction.setAllowRebidAfterWithdrawal(request.allowRebidAfterWithdrawalOrDefault());
        AuctionEntity saved = auctions.saveAndFlush(auction);
        notices.opened(saved);
        return AuctionResponseDto.from(saved);
    }
}
