package com.utn.socialnotifications.notifications.templates.community;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import com.utn.socialnotifications.notifications.listener.CommunityEventsListener;
import com.utn.socialnotifications.notifications.service.NotificationService;
import com.utn.socialnotifications.support.PostgresIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Producer fixtures through the real catalog, templates, deduplication and Postgres bell storage. */
class CommunityNotificationsIntegrationTest extends PostgresIntegrationTest {

    @Autowired private NotificationService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper mapper;

    /** Users is external; every recipient is reported as a member of the event organization. */
    @MockitoBean private UserDirectoryService userDirectoryService;

    @BeforeEach
    void everyRecipientBelongsToTheOrganization() {
        when(userDirectoryService.byIds(anyList(), any())).thenAnswer(invocation -> {
            List<UUID> ids = invocation.getArgument(0);
            return ids.stream()
                    .map(id -> new DirectoryBatchEntry(id, true, "Test", "User", "STUDENT", "ACTIVE"))
                    .toList();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"answer_received", "comment_received", "answer_accepted", "content_moderated",
            "agent_reply_ready", "reports_pending_reminder", "teacher_validation_changed",
            "report_reviewed", "moderator_assignment_changed", "content_edited", "challenge_resolutions_released",
            "report_created"})
    void producerEventBecomesOneReadableBellNoticeWithItsDestination(final String suffix) throws Exception {
        String raw = new ClassPathResource("contracts/community_" + suffix + ".json")
                .getContentAsString(StandardCharsets.UTF_8);
        var envelope = mapper.readTree(raw);
        UUID eventId = UUID.randomUUID();
        ((com.fasterxml.jackson.databind.node.ObjectNode) envelope).put("event_id", eventId.toString());
        raw = mapper.writeValueAsString(envelope);
        CommunityEventsListener listener = new CommunityEventsListener(service);
        listener.onCommunityEvent(raw, mock(Acknowledgment.class));
        listener.onCommunityEvent(raw, mock(Acknowledgment.class));
        var payload = envelope.get("payload");
        String type = envelope.get("event_type").asText();
        var rows = jdbc.queryForList("SELECT title, body, target_url, organization_id, user_id "
                + "FROM user_notifications WHERE notification_type = ?", type);
        assertEquals(1, rows.size(), type);
        Map<String, Object> row = rows.getFirst();
        assertEquals(payload.get("link").asText(), row.get("target_url"));
        assertEquals(envelope.get("organization_id").asText(), row.get("organization_id").toString());
        assertEquals(payload.get("recipient_user_id").asText(), row.get("user_id").toString());
        assertFalse(row.get("title").toString().isBlank());
        String body = row.get("body").toString();
        assertFalse(body.contains("{{"), body);
        assertFalse(body.contains("recipient_user_id"), body);
        if ("content_moderated".equals(suffix)) {
            // Hidden content arrives without a title, so the moderation notice never shows one (#377).
            assertEquals(payload.get("action_label").asText() + ". Motivo: " + payload.get("reason").asText() + ".",
                    body);
        } else if (payload.has("post_title")) {
            assertTrue(body.contains(payload.get("post_title").asText()), body);
        }
        if ("report_created".equals(suffix)) {
            assertTrue(body.contains(payload.get("target_type").asText()), body);
            assertTrue(body.contains(payload.get("reason").asText()), body);
        }
    }

    @Test
    void silencedComunidadPreventsCommunityNoticeInBell() throws Exception {
        UUID recipientId = UUID.randomUUID();
        jdbc.update("INSERT INTO notification_preferences (user_id, category, enabled, sound_enabled, chat_sound_enabled, updated_at) "
                + "VALUES (?, 'COMUNIDAD', false, true, true, CURRENT_TIMESTAMP)", recipientId);

        String raw = new ClassPathResource("contracts/community_answer_received.json")
                .getContentAsString(StandardCharsets.UTF_8);
        var envelope = mapper.readTree(raw);
        UUID eventId = UUID.randomUUID();
        ((com.fasterxml.jackson.databind.node.ObjectNode) envelope).put("event_id", eventId.toString());
        ((com.fasterxml.jackson.databind.node.ObjectNode) envelope.get("payload")).put("recipient_user_id", recipientId.toString());
        raw = mapper.writeValueAsString(envelope);

        CommunityEventsListener listener = new CommunityEventsListener(service);
        listener.onCommunityEvent(raw, mock(Acknowledgment.class));

        var rows = jdbc.queryForList("SELECT id FROM user_notifications WHERE user_id = ?", recipientId);
        assertTrue(rows.isEmpty(), "No notice should be created in the bell when Comunidad is silenced");
    }
}
