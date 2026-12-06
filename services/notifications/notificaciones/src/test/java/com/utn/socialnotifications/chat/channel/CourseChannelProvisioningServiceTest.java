package com.utn.socialnotifications.chat.channel;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.model.ChannelStatus;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Provisioning and roster sync of the course group channel (HU3/1, T01 and T03).
 *
 * <p>Not transactional on purpose: provisioning runs in its own transaction, which only sees committed
 * projection rows. Every test uses fresh identifiers, so committed data does not leak between them.</p>
 */
@SpringBootTest
@DisplayName("HU3/1 / T01 — Course group channel provisioning")
class CourseChannelProvisioningServiceTest {

    @Autowired
    private CourseChannelProvisioningService provisioning;

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository channelMemberRepository;

    @Test
    @DisplayName("An active course gets an active group channel with its roster")
    void anActiveCourseGetsAnActiveChannelWithItsRoster() {
        UUID courseId = course(CourseStatus.ACTIVE);
        UUID student = UUID.randomUUID();
        UUID professor = UUID.randomUUID();
        enroll(courseId, student, ParticipantRole.STUDENT);
        enroll(courseId, professor, ParticipantRole.PROFESSOR);

        provisioning.provision(courseId);

        ChatChannel channel = groupChannel(courseId);
        assertThat(channel.getRoomKind()).isEqualTo(RoomKind.GROUP);
        assertThat(channel.getStatus()).isEqualTo(ChannelStatus.ACTIVE);
        assertThat(channel.getCourseId()).isEqualTo(courseId);
        assertThat(channel.isAcademicRecord()).isTrue();
        assertThat(members(channel.getId()))
                .extracting(ChatChannelMember::getUserId)
                .containsExactlyInAnyOrder(student, professor);
    }

    @Test
    @DisplayName("A draft course gets a hidden draft channel")
    void aDraftCourseGetsADraftChannel() {
        UUID courseId = course(CourseStatus.DRAFT);
        enroll(courseId, UUID.randomUUID(), ParticipantRole.PROFESSOR);

        provisioning.provision(courseId);

        assertThat(groupChannel(courseId).getStatus()).isEqualTo(ChannelStatus.DRAFT);
    }

    @Test
    @DisplayName("An archived course gets a read-only channel that left the directory")
    void anArchivedCourseGetsAReadOnlyChannel() {
        UUID courseId = course(CourseStatus.ARCHIVED);

        provisioning.provision(courseId);

        ChatChannel channel = groupChannel(courseId);
        assertThat(channel.getStatus()).isEqualTo(ChannelStatus.READ_ONLY);
        assertThat(channel.isArchived()).isTrue();
    }

    @Test
    @DisplayName("Provisioning is idempotent and follows the roster")
    void provisioningIsIdempotentAndFollowsTheRoster() {
        UUID courseId = course(CourseStatus.ACTIVE);
        UUID first = UUID.randomUUID();
        enroll(courseId, first, ParticipantRole.STUDENT);
        provisioning.provision(courseId);

        UUID second = UUID.randomUUID();
        enroll(courseId, second, ParticipantRole.STUDENT);
        final CourseMembershipProjection left = membershipRepository.findByCourseIdAndUserId(courseId, first)
                .orElseThrow();
        left.deactivate(Instant.now());
        membershipRepository.saveAndFlush(left);
        provisioning.provision(courseId);

        UUID channelId = groupChannel(courseId).getId();
        assertThat(channelRepository.findByPairKey(ConversationKeys.group(courseId))).isPresent();
        assertThat(members(channelId))
                .extracting(ChatChannelMember::getUserId)
                .containsExactly(second);
    }

    @Test
    @DisplayName("isInSync says whether the channel holds exactly the roster, and writes nothing")
    void isInSyncComparesTheChannelWithTheRoster() {
        UUID courseId = course(CourseStatus.ACTIVE);
        enroll(courseId, UUID.randomUUID(), ParticipantRole.STUDENT);

        assertThat(provisioning.isInSync(courseId)).isFalse();
        assertThat(channelRepository.findByPairKey(ConversationKeys.group(courseId))).isEmpty();

        provisioning.provision(courseId);
        assertThat(provisioning.isInSync(courseId)).isTrue();

        enroll(courseId, UUID.randomUUID(), ParticipantRole.STUDENT);
        assertThat(provisioning.isInSync(courseId)).isFalse();
        assertThat(members(groupChannel(courseId).getId())).hasSize(1);

        provisioning.provision(courseId);
        assertThat(provisioning.isInSync(courseId)).isTrue();
        assertThat(members(groupChannel(courseId).getId())).hasSize(2);
    }

    @Test
    @DisplayName("isInSync sees somebody who left the roster but still sits in the channel")
    void isInSyncSeesAMemberWhoLeftTheRoster() {
        UUID courseId = course(CourseStatus.ACTIVE);
        UUID leaving = UUID.randomUUID();
        enroll(courseId, leaving, ParticipantRole.STUDENT);
        enroll(courseId, UUID.randomUUID(), ParticipantRole.STUDENT);
        provisioning.provision(courseId);
        final CourseMembershipProjection left = membershipRepository.findByCourseIdAndUserId(courseId, leaving)
                .orElseThrow();
        left.deactivate(Instant.now());
        membershipRepository.saveAndFlush(left);

        assertThat(provisioning.isInSync(courseId)).isFalse();
        assertThat(members(groupChannel(courseId).getId())).hasSize(2);
    }

    private UUID course(final CourseStatus status) {
        UUID courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, status, Instant.now()));
        return courseId;
    }

    private void enroll(final UUID courseId, final UUID userId, final ParticipantRole role) {
        membershipRepository.saveAndFlush(new CourseMembershipProjection(courseId, userId, role, Instant.now()));
    }

    private ChatChannel groupChannel(final UUID courseId) {
        return channelRepository.findByPairKey(ConversationKeys.group(courseId)).orElseThrow();
    }

    private List<ChatChannelMember> members(final UUID channelId) {
        return channelMemberRepository.findByChannelIdAndLeftAtIsNull(channelId);
    }
}
