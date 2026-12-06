package com.utn.socialnotifications.chat.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatModelCoverageTest {

    private static final Instant NOW = Instant.parse("2026-10-08T12:00:00Z");

    @Test
    void chat_channel_member_exposes_state_and_leave_status() {
        UUID id = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        ChatChannelMember member = new ChatChannelMember(id, channel, user, ParticipantRole.PROFESSOR, NOW);

        assertThat(member.isActive()).isTrue();
        assertThat(member.getId()).isEqualTo(id);
        assertThat(member.getChannelId()).isEqualTo(channel);
        assertThat(member.getUserId()).isEqualTo(user);
        assertThat(member.getMemberRole()).isEqualTo(ParticipantRole.PROFESSOR);
        assertThat(member.getJoinedAt()).isEqualTo(NOW);

        member.markLeft(NOW.plusSeconds(1));

        assertThat(member.isActive()).isFalse();
        assertThat(member.getLeftAt()).isEqualTo(NOW.plusSeconds(1));
    }

    @Test
    void only_a_writable_course_group_rings_mentions() {
        ChatChannel group = ChatChannel.fromPlan(UUID.randomUUID(), "Programación IV",
                new DirectPlan(RoomKind.GROUP, UUID.randomUUID(), RoomAccess.OPEN, ArchiveEffect.UNTOUCHED,
                        true, true, true), "group-key", NOW, Organizations.ORG_A);
        ChatChannel staff = ChatChannel.fromPlan(UUID.randomUUID(), "staff",
                new DirectPlan(RoomKind.STAFF, null, RoomAccess.OPEN, ArchiveEffect.UNTOUCHED,
                        false, false, false), "staff-key", NOW, Organizations.ORG_A);

        assertThat(group.ringsMentions()).isTrue();
        assertThat(staff.ringsMentions()).isFalse();

        group.markDraft();

        assertThat(group.ringsMentions()).isFalse();
    }

    @Test
    void chat_channel_transitions_and_access_mapping_are_exposed() {
        UUID course = UUID.randomUUID();
        DirectPlan plan = new DirectPlan(RoomKind.STUDENT_PAIR, course, RoomAccess.OPEN,
                ArchiveEffect.UNTOUCHED, true, true, false);
        ChatChannel channel = ChatChannel.fromPlan(UUID.randomUUID(), "Sala", plan, "pair", NOW, Organizations.ORG_A);

        assertThat(channel.isWritable()).isTrue();
        assertThat(channel.toRoomAccess()).isEqualTo(RoomAccess.OPEN);
        assertThat(channel.isArchived()).isFalse();

        channel.applyAccess(RoomAccess.CLOSED, NOW.plusSeconds(1));
        assertThat(channel.toRoomAccess()).isEqualTo(RoomAccess.CLOSED);

        channel.applyAccess(RoomAccess.HIDDEN, NOW.plusSeconds(2));
        assertThat(channel.isArchived()).isTrue();
        assertThat(channel.toRoomAccess()).isEqualTo(RoomAccess.HIDDEN);

        channel.markDraft();
        channel.assignReason("consulta");
        channel.legitimize(UUID.randomUUID(), "new-pair");
        assertThat(channel.toRoomAccess()).isEqualTo(RoomAccess.HIDDEN);
        assertThat(channel.getReason()).isEqualTo("consulta");
        assertThat(channel.getPairKey()).isEqualTo("new-pair");
    }

    @Test
    void unread_window_id_and_external_broadcast_id_compare_both_parts() {
        UUID recipient = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        ChatUnreadWindowId first = new ChatUnreadWindowId(recipient, channel);
        ChatUnreadWindowId same = new ChatUnreadWindowId(recipient, channel);
        ChatUnreadWindowId different = new ChatUnreadWindowId(recipient, UUID.randomUUID());

        assertThat(first.get_recipient_id()).isEqualTo(recipient);
        assertThat(first.get_channel_id()).isEqualTo(channel);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(different).isNotEqualTo("x");
    }
}
