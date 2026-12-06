package com.utn.socialnotifications.chat.block;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Persistence for directed peer blocks (HU-13 T01).
 */
@Repository
public interface ChatUserBlockRepository extends JpaRepository<ChatUserBlock, UUID> {

    /**
     * Returns the block row for a given ordered pair, regardless of whether it is active.
     *
     * @param blockerId who placed the block.
     * @param blockedId who was blocked.
     * @return the block row, if it exists.
     */
    Optional<ChatUserBlock> findByBlockerIdAndBlockedId(UUID blockerId, UUID blockedId);

    /**
     * Returns true when an active block from {@code blockerId} toward {@code blockedId} exists.
     *
     * @param blockerId who placed the block.
     * @param blockedId who is blocked.
     * @return true when the block is active.
     */
    boolean existsByBlockerIdAndBlockedIdAndActiveTrue(UUID blockerId, UUID blockedId);

    /**
     * Returns true when there is an active block between {@code a} and {@code b} in either direction.
     *
     * @param a one of the users.
     * @param b the other user.
     * @return true when either user has blocked the other and the block is active.
     */
    @Query("SELECT CASE WHEN COUNT(block) > 0 THEN true ELSE false END "
            + "FROM ChatUserBlock block WHERE block.active = true "
            + "AND ((block.blockerId = :a AND block.blockedId = :b) OR (block.blockerId = :b AND block.blockedId = :a))")
    boolean existsActiveBetween(@Param("a") UUID a, @Param("b") UUID b);

    /**
     * Lists the people the caller currently blocks, newest first.
     *
     * @param blockerId who placed the blocks.
     * @return active blocks placed by that person.
     */
    List<ChatUserBlock> findByBlockerIdAndActiveTrueOrderByCreatedAtDesc(UUID blockerId);
}
