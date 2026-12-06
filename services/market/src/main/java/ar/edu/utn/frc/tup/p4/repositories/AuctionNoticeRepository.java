package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionNoticeEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Persistence of the auction notices (US-8395 / Task-11471).
 */
public interface AuctionNoticeRepository extends JpaRepository<AuctionNoticeEntity, Long> {

    /**
     * Tells whether the business fact was already announced.
     *
     * @param dedupeKey business fact key
     * @return {@code true} when a notice exists for it
     */
    boolean existsByDedupeKey(String dedupeKey);

    /**
     * Reads the oldest notices in a state.
     *
     * @param status state to select
     * @param limit  maximum number of rows
     * @return notices ordered by identifier
     */
    List<AuctionNoticeEntity> findByStatusOrderByIdAsc(AuctionNoticeStatus status, Limit limit);

    /**
     * Lists the auctions that reached a terminal state after {@code since},
     * opened at some point, and have no final notice yet: the ones whose
     * terminal state was committed by a path that does not record its own
     * notice, such as the settlement closing.
     *
     * @param statuses terminal states to look at
     * @param finals   notice types that announce a terminal state
     * @param since    oldest {@code updated_at} considered, so a deploy does
     *                 not announce auctions that ended long ago
     * @param limit    maximum number of auctions
     * @return auction identifiers, ordered
     */
    @Query("""
            select a.id from AuctionEntity a
            where a.status in :statuses and a.startsAt is not null and a.updatedAt >= :since
            and not exists (select 1 from AuctionNoticeEntity n
                            where n.auctionId = a.id and n.eventType in :finals)
            order by a.id asc
            """)
    List<UUID> findTerminalWithoutFinalNotice(@Param("statuses") Collection<AuctionStatus> statuses,
                                              @Param("finals") Collection<AuctionNoticeType> finals,
                                              @Param("since") LocalDateTime since, Limit limit);
}
