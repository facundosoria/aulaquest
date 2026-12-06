package com.utn.socialnotifications.chat.channel;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.listener.CourseLifecycleEventListener;
import com.utn.socialnotifications.chat.model.ChannelStatus;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Drives the real path from a course event to the group channel with real commits: the projection
 * transaction finishes, the after-commit hook fires, and the channel must be readable afterwards.
 *
 * <p>The class is deliberately not transactional. A test-managed transaction would roll back and
 * keep the after-commit hook from ever firing, hiding the bug this guards: provisioning joining the
 * already finished projection transaction and losing its writes.</p>
 */
@SpringBootTest
@DisplayName("Course channel provisioning commits its own writes")
@SuppressWarnings("PMD.CommentSize")
class CourseChannelProvisioningCommitIntegrationTest {

    /** Consumer of the courses topic, called as Kafka would call it. */
    @Autowired
    private CourseLifecycleEventListener listener;

    /** Channels, read outside any transaction. */
    @Autowired
    private ChatChannelRepository channels;

    /** Members, read outside any transaction. */
    @Autowired
    private ChatChannelMemberRepository members;

    @Test
    @DisplayName("an activated course with enrolled students gets its committed group channel")
    void activatedCourseGetsItsGroupChannel() {
        final UUID courseId = UUID.randomUUID();
        final UUID ada = UUID.randomUUID();
        final UUID bea = UUID.randomUUID();

        send("COURSE_COHORT_ACTIVATED", courseId, null);
        send("STUDENT_ENROLLED", courseId, ada);
        send("STUDENT_ENROLLED", courseId, bea);

        final ChatChannel channel = groupChannel(courseId).orElseThrow();
        assertThat(channel.getRoomKind()).isEqualTo(RoomKind.GROUP);
        assertThat(channel.getStatus()).isEqualTo(ChannelStatus.ACTIVE);
        assertThat(memberIds(channel)).containsExactlyInAnyOrder(ada, bea);
    }

    @Test
    @DisplayName("a later event keeps one group channel and syncs the new member")
    void laterEventKeepsOneChannelAndSyncsMembers() {
        final UUID courseId = UUID.randomUUID();
        final UUID ada = UUID.randomUUID();
        final UUID bea = UUID.randomUUID();
        send("COURSE_COHORT_ACTIVATED", courseId, null);
        send("STUDENT_ENROLLED", courseId, ada);
        final UUID firstChannelId = groupChannel(courseId).orElseThrow().getId();

        send("STUDENT_ENROLLED", courseId, bea);

        final ChatChannel channel = groupChannel(courseId).orElseThrow();
        assertThat(channel.getId()).isEqualTo(firstChannelId);
        assertThat(channels.findByCourseId(courseId)).hasSize(1);
        assertThat(memberIds(channel)).containsExactlyInAnyOrder(ada, bea);
    }

    @Test
    @DisplayName("a draft course gets its channel but it stays hidden as a draft")
    void draftCourseStaysHidden() {
        final UUID courseId = UUID.randomUUID();
        final UUID ada = UUID.randomUUID();

        send("COURSE_COHORT_CREATED", courseId, null);
        send("STUDENT_ENROLLED", courseId, ada);

        final ChatChannel channel = groupChannel(courseId).orElseThrow();
        assertThat(channel.getStatus()).isEqualTo(ChannelStatus.DRAFT);
        assertThat(memberIds(channel)).containsExactly(ada);
    }

    private Optional<ChatChannel> groupChannel(final UUID courseId) {
        return channels.findByPairKey(ConversationKeys.group(courseId));
    }

    private List<UUID> memberIds(final ChatChannel channel) {
        return members.findByChannelIdAndLeftAtIsNull(channel.getId()).stream()
                .map(ChatChannelMember::getUserId)
                .toList();
    }

    private void send(final String type, final UUID courseId, final UUID studentId) {
        final String student = studentId == null ? "" : ",\"student_id\":\"" + studentId + "\"";
        final String json = "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + type
                + "\",\"event_version\":1,\"organization_id\":\"" + Organizations.ORG_A + "\",\"payload\":{\"course_cohort_id\":\"" + courseId + "\"" + student + "}}";
        listener.onCourseEvent(json, () -> { });
    }
}
