package com.utn.socialnotifications.chat.block;

import com.utn.socialnotifications.chat.request.RequestAudience;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Directed peer blocks for the global chat (HU-13).
 *
 * <p>A block of A → B only stops B from writing to A. Blocking again reactivates the same row.
 * Unblocking is idempotent.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChatUserBlockService {

    /** Persisted blocks. */
    private final ChatUserBlockRepository blocks;

    /** Who can be named in a block. */
    private final RequestAudience audience;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param blockRepository persisted blocks.
     * @param requestAudience who can be named in a block.
     * @param serviceClock clock.
     */
    public ChatUserBlockService(final ChatUserBlockRepository blockRepository,
                                final RequestAudience requestAudience,
                                final Clock serviceClock) {
        this.blocks = blockRepository;
        this.audience = requestAudience;
        this.clock = serviceClock;
    }

    /**
     * Blocks a person. Blocking again reactivates the existing row.
     *
     * @param blockerId caller.
     * @param blockedId person being blocked.
     * @return the active block.
     */
    @Transactional
    public ChatUserBlock block(final UUID blockerId, final UUID blockedId) {
        if (blockerId.equals(blockedId)) {
            throw InvalidChatRequestException.invalid("user_id");
        }
        audience.requireListed(blockedId);
        final ChatUserBlock existing = blocks.findByBlockerIdAndBlockedId(blockerId, blockedId)
                .orElseGet(() -> new ChatUserBlock(UUID.randomUUID(), blockerId, blockedId, clock.instant()));
        existing.activate();
        return blocks.save(existing);
    }

    /**
     * Removes a block. Unblocking somebody who was not blocked changes nothing.
     *
     * @param blockerId caller.
     * @param blockedId person being unblocked.
     */
    @Transactional
    public void unblock(final UUID blockerId, final UUID blockedId) {
        blocks.findByBlockerIdAndBlockedId(blockerId, blockedId).ifPresent(block -> {
            block.deactivate();
            blocks.save(block);
        });
    }

    /**
     * Lists the people the caller currently blocks.
     *
     * @param blockerId caller.
     * @return active blocks.
     */
    @Transactional(readOnly = true)
    public List<ChatUserBlock> listBlocked(final UUID blockerId) {
        return blocks.findByBlockerIdAndActiveTrueOrderByCreatedAtDesc(blockerId);
    }

    /**
     * Returns whether {@code blockerId} currently blocks {@code blockedId}.
     *
     * @param blockerId who would have placed the block.
     * @param blockedId who would be blocked.
     * @return true when the block is active.
     */
    @Transactional(readOnly = true)
    public boolean isBlocked(final UUID blockerId, final UUID blockedId) {
        return blocks.existsByBlockerIdAndBlockedIdAndActiveTrue(blockerId, blockedId);
    }
}
