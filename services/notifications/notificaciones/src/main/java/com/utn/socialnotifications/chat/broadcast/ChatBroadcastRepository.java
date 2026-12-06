package com.utn.socialnotifications.chat.broadcast;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Diffusion campaigns.
 */
public interface ChatBroadcastRepository extends JpaRepository<ChatBroadcast, UUID> {

    /**
     * Lists the campaigns of one sender, newest first.
     *
     * @param senderId sender.
     * @param pageable page request.
     * @return one page of campaigns.
     */
    Page<ChatBroadcast> findBySenderIdOrderByCreatedAtDesc(UUID senderId, Pageable pageable);

    /**
     * Finds the campaign created by one sender under an idempotency key.
     *
     * @param senderId sender.
     * @param requestId idempotency key.
     * @return the campaign, if it exists.
     */
    Optional<ChatBroadcast> findBySenderIdAndRequestId(UUID senderId, String requestId);
}
