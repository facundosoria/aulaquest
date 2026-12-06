package com.utn.socialnotifications.chat.service;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.dto.ChatChannelPage;
import com.utn.socialnotifications.chat.model.ChannelStatus;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * Chat use cases. Sending a message is not here: it has one path, {@code SendMessageUseCase}.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChatService {

    /** Channels. */
    private final ChatChannelRepository channelRepository;

    /** Memberships, to read the caller's role. */
    private final ChatChannelMemberRepository memberRepository;

    /**
     * Creates the chat service.
     *
     * @param channels channel repository.
     * @param members membership repository.
     */
    public ChatService(final ChatChannelRepository channels, final ChatChannelMemberRepository members) {
        this.channelRepository = channels;
        this.memberRepository = members;
    }

    /**
     * Lists the channels a person belongs to.
     *
     * @param userId caller identifier, from the gateway.
     * @return that person's channels.
     */
    public List<ChatChannel> listChannels(final UUID userId) {
        final List<ChatChannel> visible = new ArrayList<>();
        for (final ChatChannel channel : channelRepository.findAllForMember(userId)) {
            if (isVisibleTo(channel, userId)) {
                visible.add(channel);
            }
        }
        return visible;
    }

    /**
     * Lists one page of channels a person belongs to directly from the repository.
     *
     * @param userId caller identifier, from the gateway.
     * @param page zero-based page index.
     * @param size page size.
     * @return paginated channels.
     */
    public ChatChannelPage listChannels(final UUID userId, final int page, final int size) {
        final int safePage = Math.max(0, page);
        final int safeSize = Math.max(1, size);
        final Pageable pageable = PageRequest.of(safePage, safeSize);
        final Page<ChatChannel> result = channelRepository.findVisibleForMember(userId, pageable);
        return new ChatChannelPage(
                result.getContent(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        );
    }

    /**
     * Whether a channel is listed to this person.
     *
     * <p>A draft course channel is listed only to its teachers, and a channel that left the
     * directory is listed to nobody (HU3/1, CA4).</p>
     *
     * @param channel channel.
     * @param userId person asking.
     * @return true when it should be listed.
     */
    private boolean isVisibleTo(final ChatChannel channel, final UUID userId) {
        if (channel.getStatus() == ChannelStatus.DRAFT) {
            return memberRepository.findByChannelIdAndUserIdAndLeftAtIsNull(channel.getId(), userId)
                    .map(member -> member.getMemberRole() == ParticipantRole.PROFESSOR)
                    .orElse(false);
        }
        return channel.toRoomAccess() != RoomAccess.HIDDEN;
    }
}
