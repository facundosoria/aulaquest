package com.utn.socialnotifications.chat.mute.repository;

import com.utn.socialnotifications.chat.mute.model.ChatChannelMute;
import com.utn.socialnotifications.chat.mute.model.ChatChannelMuteId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Mute preferences, one row per person and channel.
 *
 * <p>A channel with no row here is audible, so a query that finds nothing is the answer, never a
 * missing case to handle.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChatChannelMuteRepository extends JpaRepository<ChatChannelMute, ChatChannelMuteId> {

    /**
     * Finds what a person decided about one channel.
     *
     * @param channelId channel identifier.
     * @param userId user identifier.
     * @return the preference, if the person ever set one.
     */
    Optional<ChatChannelMute> findByChannelIdAndUserId(UUID channelId, UUID userId);

    /**
     * Lists every preference a person has set, muted or not.
     *
     * @param userId user identifier.
     * @return their preferences.
     */
    List<ChatChannelMute> findByUserId(UUID userId);

    /**
     * Lists the channels a person silenced.
     *
     * <p>It resolves the whole chat list in one call, so the listing never asks channel by channel
     * (HU3/17, T04). It returns identifiers rather than rows because the caller only needs to know
     * which ones to mark.</p>
     *
     * @param userId user identifier.
     * @return identifiers of the muted channels.
     */
    @Query("""
            SELECT m.channelId
            FROM ChatChannelMute m
            WHERE m.userId = :userId
              AND m.muted = true
            """)
    List<UUID> findMutedChannelIds(@Param("userId") UUID userId);

    /**
     * Lists the people who silenced one channel.
     *
     * <p>The reverse of the query above, for the send path: every message walks the channel's
     * members to decide who to notify, so the preferences are read once for the channel instead of
     * once per member (HU3/17, T03).</p>
     *
     * @param channelId channel identifier.
     * @return identifiers of the members who muted it.
     */
    @Query("""
            SELECT m.userId
            FROM ChatChannelMute m
            WHERE m.channelId = :channelId
              AND m.muted = true
            """)
    List<UUID> findMutedUserIds(@Param("channelId") UUID channelId);
}
