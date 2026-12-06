package com.utn.socialnotifications.chat.roster;

import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.live.ChannelAccessNotice;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.model.ChannelStatus;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * When a cohort stops being active, a student pair stays writable only while
 * the two people still share some other active cohort.
 */
@Service
public class StudentPairCloser {

    /** A direct pair has two members. */
    private static final int PAIR_SIZE = 2;

    /** Channels. */
    private final ChatChannelRepository channels;

    /** Members of a channel. */
    private final ChatChannelMemberRepository members;

    /** Enrollments. */
    private final CourseRosterRepository roster;

    /** Tells the connected clients the channel closed. */
    private final ChatDelivery delivery;

    /**
     * Creates the closer.
     *
     * @param channelRepository channels.
     * @param memberRepository members.
     * @param courseRoster enrollments.
     * @param chatDelivery live notice.
     */
    public StudentPairCloser(final ChatChannelRepository channelRepository,
                             final ChatChannelMemberRepository memberRepository,
                             final CourseRosterRepository courseRoster,
                             final ChatDelivery chatDelivery) {
        this.channels = channelRepository;
        this.members = memberRepository;
        this.roster = courseRoster;
        this.delivery = chatDelivery;
    }

    /**
     * Reassigns or closes the active student pairs of one cohort.
     *
     * @param cohortId cohort that just stopped being active.
     */
    @Transactional
    public void onCohortClosed(final UUID cohortId) {
        Instant changedAt = Instant.now();
        for (ChatChannel channel : channels.findByCourseIdAndStatus(cohortId, ChannelStatus.ACTIVE)) {
            if (channel.getRoomKind() != RoomKind.STUDENT_PAIR) {
                continue;
            }
            List<UUID> pair = memberIds(channel.getId());
            if (pair.size() != PAIR_SIZE) {
                continue;
            }
            List<UUID> stillShared = roster.findSharedActiveCourses(pair.get(0), pair.get(1));
            if (stillShared.isEmpty()) {
                channel.applyAccess(RoomAccess.CLOSED, changedAt);
                channels.save(channel);
                tell(pair, channel.getId());
            } else {
                UUID nextCourse = stillShared.get(0);
                String pairKey = ConversationKeys.direct(RoomKind.STUDENT_PAIR, nextCourse,
                        pair.get(0), pair.get(1));
                channel.legitimize(nextCourse, pairKey);
                channels.save(channel);
            }
        }
    }

    private List<UUID> memberIds(final UUID channelId) {
        return members.findByChannelIdAndLeftAtIsNull(channelId).stream()
                .map(ChatChannelMember::getUserId)
                .toList();
    }

    private void tell(final List<UUID> pair, final UUID channelId) {
        ChannelAccessNotice notice = new ChannelAccessNotice(channelId, ChannelStatus.READ_ONLY.name());
        for (UUID userId : pair) {
            delivery.notifyChannelStatus(userId, notice);
        }
    }
}
