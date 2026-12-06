package com.utn.socialnotifications.chat.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * T08 metric names and tags must stay bounded and snake_case.
 */
class ChatNotificationMetricsTest {

    @Test
    void recordsTheFiveExpectedSeries() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ChatNotificationMetrics metrics = new ChatNotificationMetrics(registry);

        metrics.recordPublished(ChannelType.COURSE_GROUP);
        metrics.recordSuppressedByPresence(ChannelType.STUDENT_DIRECT);
        metrics.recordSuppressedByModeration(ChannelType.TEACHER_DIRECT, ModerationStatus.PENDING);
        metrics.recordGroupingSaved(RoomKind.GROUP, 20);
        metrics.recordWindowCancelled(RoomKind.STAFF);

        assertEquals(1.0D, registry.get(ChatNotificationMetrics.EVENTS_PUBLISHED)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "course_group").counter().count());
        assertEquals(1.0D, registry.get(ChatNotificationMetrics.SUPPRESSED_PRESENCE)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "student_direct").counter().count());
        assertEquals(1.0D, registry.get(ChatNotificationMetrics.SUPPRESSED_MODERATION)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "teacher_direct")
                .tag(ChatNotificationMetrics.TAG_DECISION, ChatNotificationMetrics.DECISION_PENDING_RETAINED)
                .counter().count());
        assertEquals(19.0D, registry.get(ChatNotificationMetrics.GROUPING_EVENTS_SAVED)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "course_group").counter().count());
        assertEquals(1.0D, registry.get(ChatNotificationMetrics.UNREAD_WINDOWS_CANCELLED)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "support").counter().count());
    }

    @Test
    void tagsStayBoundedAndNeverCarryIdentifiers() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ChatNotificationMetrics metrics = new ChatNotificationMetrics(registry);
        Set<String> allowedTags = Set.of(ChatNotificationMetrics.TAG_CHANNEL_TYPE, ChatNotificationMetrics.TAG_DECISION);

        metrics.recordPublished(ChannelType.COURSE_GROUP);
        metrics.recordSuppressedByPresence(ChannelType.STUDENT_DIRECT);
        metrics.recordSuppressedByModeration(ChannelType.SUPPORT, ModerationStatus.BLOCKED);
        metrics.recordGroupingSaved(RoomKind.GROUP, 2);
        metrics.recordWindowCancelled(RoomKind.ADMIN_DIRECT);

        for (Meter meter : registry.getMeters()) {
            assertTrue(isSnakeCase(meter.getId().getName()), meter.getId().getName());
            for (Tag tag : meter.getId().getTags()) {
                assertTrue(allowedTags.contains(tag.getKey()), tag.toString());
                assertTrue(isSnakeCase(tag.getKey()), tag.getKey());
                assertTrue(isSnakeCase(tag.getValue()), tag.getValue());
                assertFalse(tag.getKey().endsWith("_id"), tag.getKey());
            }
        }
    }

    private static boolean isSnakeCase(final String value) {
        return value.matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
    }
}
