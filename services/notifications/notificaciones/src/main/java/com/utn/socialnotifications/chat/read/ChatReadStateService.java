package com.utn.socialnotifications.chat.read;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageReceiptRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageReceiptRepository.MemberReadState;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read state of a channel: who read up to which instant.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChatReadStateService {

    /** Default page size. */
    static final int DEFAULT_PAGE_SIZE = 50;

    /** Largest accepted page size. */
    static final int MAX_PAGE_SIZE = 50;

    /** Channels. */
    private final ChatChannelRepository channels;

    /** Members. */
    private final ChatChannelMemberRepository members;

    /** Receipts. */
    private final ChatMessageReceiptRepository receipts;

    /**
     * Creates the service.
     *
     * @param channelRepository channels.
     * @param memberRepository members.
     * @param receiptRepository receipts.
     */
    public ChatReadStateService(final ChatChannelRepository channelRepository,
                                final ChatChannelMemberRepository memberRepository,
                                final ChatMessageReceiptRepository receiptRepository) {
        this.channels = channelRepository;
        this.members = memberRepository;
        this.receipts = receiptRepository;
    }

    /**
     * Reads the first page of one channel's state.
     *
     * @param channelId channel.
     * @param userId caller.
     * @return read state.
     */
    @Transactional(readOnly = true)
    public ChannelReadStateResponse read(final UUID channelId, final UUID userId) {
        return read(channelId, userId, 0, DEFAULT_PAGE_SIZE);
    }

    /**
     * Reads one page of a channel's state.
     *
     * @param channelId channel.
     * @param userId caller.
     * @param page zero-based page index.
     * @param size page size.
     * @return read state.
     */
    @Transactional(readOnly = true)
    public ChannelReadStateResponse read(final UUID channelId, final UUID userId, final int page, final int size) {
        final ChatChannel channel = channels.findById(channelId)
                .orElseThrow(ConversationNotFoundException::new);
        if (!members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new ChannelAccessDeniedException();
        }
        final int cappedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        final Page<ChatChannelMember> found = members.findByChannelIdAndLeftAtIsNull(channelId,
                PageRequest.of(Math.max(0, page), cappedSize));
        final List<UUID> userIds = found.getContent().stream().map(ChatChannelMember::getUserId).toList();
        final Map<UUID, Instant> lastRead = new LinkedHashMap<>();
        if (!userIds.isEmpty()) {
            for (MemberReadState row : receipts.findLastReadByChannelAndUserIds(channel.getId(), userIds)) {
                lastRead.put(row.getUserId(), row.getLastReadAt());
            }
        }
        final List<MemberReadStateResponse> rows = new ArrayList<>();
        for (ChatChannelMember member : found.getContent()) {
            rows.add(new MemberReadStateResponse(member.getUserId(), lastRead.get(member.getUserId())));
        }
        return new ChannelReadStateResponse(channelId, List.copyOf(rows), found.getNumber(),
                found.getSize(), found.getTotalElements(), found.getTotalPages());
    }
}
