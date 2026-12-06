package com.utn.socialnotifications.chat.poll;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Poll options.
 */
public interface ChatPollOptionRepository extends JpaRepository<ChatPollOption, UUID> {

    /**
     * Options of one poll, in display order.
     *
     * @param pollId poll.
     * @return options.
     */
    List<ChatPollOption> findByPollIdOrderByPositionAsc(UUID pollId);

    /**
     * Options of several polls.
     *
     * @param pollIds polls.
     * @return options.
     */
    List<ChatPollOption> findByPollIdInOrderByPollIdAscPositionAsc(Collection<UUID> pollIds);
}
