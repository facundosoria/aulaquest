package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The presence of several people, as one caller is allowed to see it (HU3/18, T02).
 *
 * <p>The chat is global: anybody the directory lists, every active student and professor, can be
 * written to, so anybody listed shows online or offline, whatever course they are in. Two different
 * things answer {@link UserPresenceStatus#UNKNOWN}, on purpose. Somebody the directory does not list
 * (an admin, an inactive account, an unknown id) is not a chat contact, and answering offline would
 * already confirm the account exists. Somebody whose presence could not be read has no state to
 * report, and inventing offline would show a wrong indicator.</p>
 *
 * <p>The visibility is resolved in one query and the presence in one more, whatever the size of the
 * batch, because the chat list asks on every render.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChatUserPresenceService {

    /** Most people one call may ask about. */
    public static final int MAX_USER_IDS = 50;

    /** Request field the cap belongs to. */
    private static final String USER_IDS_FIELD = "userIds";

    /** Global presence. */
    private final ChatUserPresence presence;

    /** Local course memberships, to count a group chat's course. */
    private final CourseMembershipProjectionRepository membershipRepository;

    /** Global directory, which decides whose presence may be shown. */
    private final DirectoryPersonRepository directoryRepository;

    /** Channels, to find the course a group chat belongs to. */
    private final ChatChannelRepository channelRepository;

    /** Channel memberships, to tell whether the caller belongs to the chat. */
    private final ChatChannelMemberRepository channelMemberRepository;

    /**
     * Creates the service.
     *
     * @param userPresence global presence.
     * @param memberships local course memberships.
     * @param directory global directory.
     * @param channels channel repository.
     * @param channelMembers channel membership repository.
     */
    public ChatUserPresenceService(final ChatUserPresence userPresence,
                                   final CourseMembershipProjectionRepository memberships,
                                   final DirectoryPersonRepository directory,
                                   final ChatChannelRepository channels,
                                   final ChatChannelMemberRepository channelMembers) {
        this.presence = userPresence;
        this.membershipRepository = memberships;
        this.directoryRepository = directory;
        this.channelRepository = channels;
        this.channelMemberRepository = channelMembers;
    }

    /**
     * How many people of a group chat's course have the application open.
     *
     * <p>It counts the course, not the room: somebody of the course who is connected and looking at
     * another chat still counts, which is what the story asks for and what the per-channel presence
     * cannot answer.</p>
     *
     * <p>Everything that cannot be answered answers the same way, with no data: a caller who does
     * not belong to the chat, a channel that does not exist, a channel with no course, and a
     * presence that could not be read. An outsider is told nothing, not even whether the channel
     * exists, which is the choice the sibling presence endpoint already makes.</p>
     *
     * @param channelId channel asked about.
     * @param callerId person asking, from their session.
     * @return the count, or no data.
     */
    @Transactional(readOnly = true)
    public ChannelOnlineCount onlineCountOf(final UUID channelId, final UUID callerId) {
        if (!channelMemberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, callerId)) {
            return ChannelOnlineCount.noData();
        }
        final UUID courseId = channelRepository.findById(channelId)
                .map(ChatChannel::getCourseId)
                .orElse(null);
        if (courseId == null) {
            return ChannelOnlineCount.noData();
        }
        final List<UUID> courseMembers = membershipRepository.findByCourseIdAndActiveTrue(courseId).stream()
                .map(CourseMembershipProjection::getUserId)
                .toList();
        return presence.onlineAmong(courseMembers)
                .map(online -> new ChannelOnlineCount(true, online.size()))
                .orElseGet(ChannelOnlineCount::noData);
    }

    /**
     * Reads what may be said about these people's presence.
     *
     * @param userIds people asked about, in the order they were asked.
     * @return one answer per distinct person, in that same order.
     * @throws InvalidChatRequestException when more than {@link #MAX_USER_IDS} people are asked for.
     */
    @Transactional(readOnly = true)
    public List<UserPresenceView> statusOf(final List<UUID> userIds) {
        final Set<UUID> asked = new LinkedHashSet<>(userIds);
        if (asked.size() > MAX_USER_IDS) {
            throw new InvalidChatRequestException(USER_IDS_FIELD, NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", MAX_USER_IDS), "Too many people asked about in one call.");
        }
        if (asked.isEmpty()) {
            return List.of();
        }
        final Set<UUID> visible = Set.copyOf(directoryRepository.findListedIds(asked));
        // Only the visible ids reach Redis: the rest have no answer to look up anyway.
        final List<UUID> toRead = asked.stream().filter(visible::contains).toList();
        final Optional<Set<UUID>> online = presence.onlineAmong(toRead);
        final List<UserPresenceView> answers = new ArrayList<>(asked.size());
        for (final UUID userId : asked) {
            answers.add(new UserPresenceView(userId, statusFor(userId, visible, online)));
        }
        return answers;
    }

    /**
     * What may be said about one person.
     *
     * @param userId person asked about.
     * @param visible people the directory lists.
     * @param online the people read as online, or empty when presence could not be read.
     * @return their status.
     */
    private UserPresenceStatus statusFor(final UUID userId, final Set<UUID> visible,
                                         final Optional<Set<UUID>> online) {
        if (!visible.contains(userId) || online.isEmpty()) {
            return UserPresenceStatus.UNKNOWN;
        }
        return online.get().contains(userId) ? UserPresenceStatus.ONLINE : UserPresenceStatus.OFFLINE;
    }
}
