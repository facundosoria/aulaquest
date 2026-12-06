package com.utn.socialnotifications.chat.mute.service;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.mute.model.ChatChannelMute;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Silencing and reactivating a channel for one person (HU3/17, HU-16).
 *
 * <p>The caller always comes from the authenticated session, never from the body, and must be an
 * active member: an unknown channel is a 404 and a known one asked for by a non-member is a 403, so
 * the endpoint never confirms that a channel exists to somebody outside it.</p>
 *
 * <p>Setting a state the channel already has is not an error. The row is an upsert and unmuting
 * flips the flag rather than deleting it, so repeating a call only moves {@code updatedAt}.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChatChannelMuteService {

    /** Channels. */
    private final ChatChannelRepository channelRepository;

    /** Memberships. */
    private final ChatChannelMemberRepository memberRepository;

    /** Mute preferences. */
    private final ChatChannelMuteRepository muteRepository;

    /**
     * Creates the service.
     *
     * @param channels channel repository.
     * @param members membership repository.
     * @param mutes mute preference repository.
     */
    public ChatChannelMuteService(final ChatChannelRepository channels,
                                  final ChatChannelMemberRepository members,
                                  final ChatChannelMuteRepository mutes) {
        this.channelRepository = channels;
        this.memberRepository = members;
        this.muteRepository = mutes;
    }

    /**
     * Applies a person's decision about one channel.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier, from the session.
     * @param muted true to stop being notified about this channel.
     * @return the state the channel ended in.
     * @throws ConversationNotFoundException when the channel does not exist.
     * @throws ChannelAccessDeniedException when the caller is not an active member.
     */
    @Transactional
    public boolean change(final UUID channelId, final UUID userId, final boolean muted) {
        requireMembership(channelId, userId);
        final Instant changedAt = Instant.now();
        final ChatChannelMute preference = muteRepository.findByChannelIdAndUserId(channelId, userId)
                .orElseGet(() -> new ChatChannelMute(channelId, userId, muted, changedAt));
        preference.change(muted, changedAt);
        muteRepository.save(preference);
        return muted;
    }

    /**
     * Lists the identifiers of channels the user has silenced (HU-16).
     *
     * @param userId user identifier.
     * @return list of muted channel identifiers.
     */
    @Transactional(readOnly = true)
    public List<UUID> listMuted(final UUID userId) {
        return muteRepository.findMutedChannelIds(userId);
    }

    /**
     * Checks if a user has silenced a channel (HU-16).
     *
     * @param channelId channel identifier.
     * @param userId user identifier.
     * @return true if silenced.
     */
    @Transactional(readOnly = true)
    public boolean isMuted(final UUID channelId, final UUID userId) {
        return muteRepository.findByChannelIdAndUserId(channelId, userId)
                .map(ChatChannelMute::isMuted)
                .orElse(false);
    }

    /**
     * Requires the channel to exist and the caller to be an active member of it.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     */
    private void requireMembership(final UUID channelId, final UUID userId) {
        if (!channelRepository.existsById(channelId)) {
            throw new ConversationNotFoundException();
        }
        if (!memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new ChannelAccessDeniedException();
        }
    }
}
