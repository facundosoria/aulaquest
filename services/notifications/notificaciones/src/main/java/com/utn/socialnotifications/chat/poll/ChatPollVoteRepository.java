package com.utn.socialnotifications.chat.poll;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Poll votes.
 */
public interface ChatPollVoteRepository extends JpaRepository<ChatPollVote, UUID> {

    /**
     * Votes of one poll.
     *
     * @param pollId poll.
     * @return votes.
     */
    List<ChatPollVote> findByPollId(UUID pollId);

    /**
     * Votes of several polls.
     *
     * @param pollIds polls.
     * @return votes.
     */
    List<ChatPollVote> findByPollIdIn(Collection<UUID> pollIds);

    /**
     * Votes of one person in one poll.
     *
     * @param pollId poll.
     * @param userId voter.
     * @return votes.
     */
    List<ChatPollVote> findByPollIdAndUserId(UUID pollId, UUID userId);

    /**
     * Removes one person's vote in one poll before writing a replacement.
     *
     * @param pollId poll.
     * @param userId voter.
     * @return number of votes removed.
     */
    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM ChatPollVote v WHERE v.pollId = :pollId AND v.userId = :userId")
    int deleteByPollIdAndUserId(@Param("pollId") UUID pollId, @Param("userId") UUID userId);
}
