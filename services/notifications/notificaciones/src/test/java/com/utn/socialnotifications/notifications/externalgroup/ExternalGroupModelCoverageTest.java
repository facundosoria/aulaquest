package com.utn.socialnotifications.notifications.externalgroup;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExternalGroupModelCoverageTest {

    @Test
    void external_group_readiness_and_touch_follow_stored_values() {
        UUID course = UUID.randomUUID();
        UUID professor = UUID.randomUUID();
        Instant now = Instant.parse("2026-10-08T12:00:00Z");
        CourseExternalGroup group = new CourseExternalGroup(course, professor, now);

        assertThat(group.getCourseId()).isEqualTo(course);
        assertThat(group.getUpdatedBy()).isEqualTo(professor);
        assertThat(group.getUpdatedAt()).isEqualTo(now);
        assertThat(group.isTelegramReady()).isFalse();
        assertThat(group.isDiscordReady()).isFalse();

        group.setTelegramChatId(" -100 ");
        group.setTelegramInviteUrl("https://t.me/+curso");
        group.setDiscordGuildId("111111111111111111");
        group.setDiscordChannelId("222222222222222222");
        group.setDiscordInviteUrl("https://discord.gg/curso");
        UUID nextProfessor = UUID.randomUUID();
        group.touch(nextProfessor, now.plusSeconds(1));

        assertThat(group.isTelegramReady()).isTrue();
        assertThat(group.isDiscordReady()).isTrue();
        assertThat(group.getDiscordGuildId()).isEqualTo("111111111111111111");
        assertThat(group.getDiscordChannelId()).isEqualTo("222222222222222222");
        assertThat(group.getTelegramChatId()).isEqualTo(" -100 ");
        assertThat(group.getTelegramInviteUrl()).isEqualTo("https://t.me/+curso");
        assertThat(group.getDiscordInviteUrl()).isEqualTo("https://discord.gg/curso");
        assertThat(group.getUpdatedBy()).isEqualTo(nextProfessor);
        assertThat(group.getUpdatedAt()).isEqualTo(now.plusSeconds(1));
    }

    @Test
    void broadcast_id_compares_event_and_consumer() {
        UUID event = UUID.randomUUID();
        CourseExternalBroadcastId id = new CourseExternalBroadcastId(event, "consumer");
        CourseExternalBroadcastId same = new CourseExternalBroadcastId(event, "consumer");
        CourseExternalBroadcastId different = new CourseExternalBroadcastId(event, "other");

        assertThat(id).isEqualTo(id).isEqualTo(same).hasSameHashCodeAs(same)
                .isNotEqualTo(different).isNotEqualTo("x");
    }
}
