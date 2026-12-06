package com.utn.socialnotifications.chat.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

/**
 * A channel is only visible to the people in it. The queries enforce that by joining on an active
 * membership rather than trusting a caller to filter afterwards, so this is where that join is
 * checked against a real database.
 */
class ChatChannelAccessIntegrationTest extends ChatPostgresIntegrationTest {

    /** Channels. */
    @Autowired
    private ChatChannelRepository channelRepository;

    /** Memberships. */
    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @Test
    void aPersonSeesTheirOwnChannelsAndNobodyElses() {
        final UUID mine = openChannel();
        final UUID someoneElses = openChannel();
        final UUID userId = UUID.randomUUID();
        join(mine, userId);
        join(someoneElses, UUID.randomUUID());

        assertThat(channelRepository.findAllForMember(userId))
                .extracting(ChatChannel::getId)
                .containsExactly(mine);
    }

    @Test
    void leavingAChannelTakesItOutOfTheList() {
        final UUID channelId = openChannel();
        final UUID userId = UUID.randomUUID();
        final ChatChannelMember membership = join(channelId, userId);

        membership.markLeft(Instant.now());
        memberRepository.saveAndFlush(membership);

        assertThat(channelRepository.findAllForMember(userId)).isEmpty();
        assertThat(channelRepository.findForMember(channelId, userId)).isEmpty();
    }

    @Test
    void findVisibleForMemberPaginatesAndFiltersDraftsAndArchived() {
        final UUID user = UUID.randomUUID();
        final UUID active1 = openChannel();
        final UUID active2 = openChannel();
        final UUID archived = openChannel();
        final UUID draft = openChannel();

        join(active1, user);
        join(active2, user);
        join(archived, user);
        join(draft, user);

        final ChatChannel archivedChannel = channelRepository.findById(archived).orElseThrow();
        archivedChannel.applyAccess(RoomAccess.HIDDEN, Instant.now());
        channelRepository.saveAndFlush(archivedChannel);

        final ChatChannel draftChannel = channelRepository.findById(draft).orElseThrow();
        draftChannel.markDraft();
        channelRepository.saveAndFlush(draftChannel);

        final Page<ChatChannel> page0 = channelRepository.findVisibleForMember(user, PageRequest.of(0, 1));
        assertThat(page0.getTotalElements()).isEqualTo(2);
        assertThat(page0.getTotalPages()).isEqualTo(2);
        assertThat(page0.getContent()).hasSize(1);

        final Page<ChatChannel> pageHuge = channelRepository.findVisibleForMember(user, PageRequest.of(100, 10));
        assertThat(pageHuge.getTotalElements()).isEqualTo(2);
        assertThat(pageHuge.getContent()).isEmpty();
    }

    @Test
    void findCourseIdsByTeacherIdFindsOnlyActiveCoursesTaughtAsProfessor() {
        final UUID course1 = UUID.randomUUID();
        final UUID course2 = UUID.randomUUID();
        final UUID courseInactive = UUID.randomUUID();
        final UUID teacherId = UUID.randomUUID();

        // 1. Channel in course 1 where teacher is active PROFESSOR
        final UUID channelCourse1 = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.courseChannel(channelCourse1, "course-1", course1));
        memberRepository.saveAndFlush(new ChatChannelMember(
                UUID.randomUUID(), channelCourse1, teacherId, ParticipantRole.PROFESSOR, Instant.now()));

        // 2. Another channel in course 1 (to test DISTINCT)
        final UUID channel2Course1 = UUID.randomUUID();
        final com.utn.socialnotifications.chat.conversation.DirectPlan plan2 =
                new com.utn.socialnotifications.chat.conversation.DirectPlan(
                        com.utn.socialnotifications.chat.conversation.RoomKind.GROUP, course1,
                        com.utn.socialnotifications.chat.conversation.RoomAccess.OPEN,
                        com.utn.socialnotifications.chat.conversation.ArchiveEffect.UNTOUCHED, true, true, true);
        channelRepository.saveAndFlush(ChatChannel.fromPlan(channel2Course1, "course-1-group", plan2,
                "test-group-2-" + channel2Course1, Instant.now(), Organizations.ORG_A));
        memberRepository.saveAndFlush(new ChatChannelMember(
                UUID.randomUUID(), channel2Course1, teacherId, ParticipantRole.PROFESSOR, Instant.now()));

        // 3. Channel in course 2 where teacher is active PROFESSOR
        final UUID channelCourse2 = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.courseChannel(channelCourse2, "course-2", course2));
        memberRepository.saveAndFlush(new ChatChannelMember(
                UUID.randomUUID(), channelCourse2, teacherId, ParticipantRole.PROFESSOR, Instant.now()));

        // 4. Channel in courseInactive where teacher left (leftAt is not null)
        final UUID channelInactive = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.courseChannel(channelInactive, "course-inactive", courseInactive));
        ChatChannelMember leftMember = new ChatChannelMember(
                UUID.randomUUID(), channelInactive, teacherId, ParticipantRole.PROFESSOR, Instant.now());
        leftMember.markLeft(Instant.now());
        memberRepository.saveAndFlush(leftMember);

        // 5. Channel where user is STUDENT, not PROFESSOR
        final UUID studentCourse = UUID.randomUUID();
        final UUID channelStudent = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.courseChannel(channelStudent, "student-course", studentCourse));
        memberRepository.saveAndFlush(new ChatChannelMember(
                UUID.randomUUID(), channelStudent, teacherId, ParticipantRole.STUDENT, Instant.now()));

        // 6. Direct channel without courseId
        final UUID directChannel = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.channel(directChannel, "direct"));
        memberRepository.saveAndFlush(new ChatChannelMember(
                UUID.randomUUID(), directChannel, teacherId, ParticipantRole.PROFESSOR, Instant.now()));

        java.util.List<UUID> courseIds = memberRepository.findCourseIdsByTeacherId(teacherId);

        assertThat(courseIds).containsExactlyInAnyOrder(course1, course2);
    }

    private UUID openChannel() {
        final UUID channelId = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.channel(channelId, "access"));
        return channelId;
    }

    private ChatChannelMember join(final UUID channelId, final UUID userId) {
        return memberRepository.saveAndFlush(new ChatChannelMember(
                UUID.randomUUID(), channelId, userId, ParticipantRole.STUDENT, Instant.now()));
    }
}
