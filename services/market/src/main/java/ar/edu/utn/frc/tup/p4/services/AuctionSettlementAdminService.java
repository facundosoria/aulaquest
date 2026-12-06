package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionSettlementAdminResponseDto;

import java.util.UUID;

/**
 * Administrator's decisions on an auction whose settlement failed (US #8397,
 * Task #8419; decision D2.4). Both are audited and idempotent: a repeated call
 * changes and sends nothing more.
 */
public interface AuctionSettlementAdminService {

    /**
     * Renews the attempt budget of the failed steps so the sweeps send them once
     * more. An auction in {@code FAILED_SETTLEMENT} goes back to the state of its
     * first unconfirmed winner step; one that is settling is left as it is, with
     * its failed steps renewed. A step whose recovery is already scheduled is
     * not touched, so a repeated request changes nothing. While the auction is
     * being cancelled the retry renews only the failed releases, never the
     * winner's charge or delivery, and is the way to recover a cancellation
     * release that ran out of attempts.
     *
     * @param organizationId organization of the auction; an auction of another one is
     *     not found
     * @param auctionId auction identifier
     * @param actorId gateway identity of the administrator
     * @return the action result and the current settlement
     * (unknown auction: not found; wrong state: conflict)
     */
    AuctionSettlementAdminResponseDto retry(UUID organizationId, UUID auctionId, String actorId);

    /**
     * Cancels a failed settlement: nothing is delivered and every remaining hold,
     * the winner's included, is released as cancelled through the loser release
     * machinery. The auction becomes {@code CANCELLED} when every release is
     * confirmed.
     *
     * @param organizationId organization of the auction; an auction of another one is
     *     not found
     * @param auctionId auction identifier
     * @param actorId gateway identity of the administrator
     * @return the action result and the current settlement
     * (unknown auction: not found; not in {@code FAILED_SETTLEMENT} or winner
     * already charged: conflict)
     */
    AuctionSettlementAdminResponseDto cancel(UUID organizationId, UUID auctionId, String actorId);
}
