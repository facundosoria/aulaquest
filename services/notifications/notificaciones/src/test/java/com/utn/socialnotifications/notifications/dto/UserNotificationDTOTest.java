package com.utn.socialnotifications.notifications.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.notifications.model.UserNotification;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserNotificationDTOTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void keepsPlainTextAndASafeTargetUrl() {
        UserNotification entity = notification("TP & Algoritmos", "cuerpo & más", "/comisiones/1/desafios/2?x=1&y=2");

        UserNotificationDTO dto = UserNotificationDTO.from(entity, "OTHER");

        assertEquals("TP & Algoritmos", dto.title());
        assertEquals("cuerpo & más", dto.body());
        assertEquals("/comisiones/1/desafios/2?x=1&y=2", dto.targetUrl());
    }

    @Test
    void dropsAJavascriptTargetUrl() {
        UserNotification entity = notification("titulo", "cuerpo", "javascript:alert(1)");

        assertNull(UserNotificationDTO.from(entity, "OTHER").targetUrl());
    }

    @Test
    void mapsLocalizationParamsAndTextSourceFromEntity() {
        UserNotification entity = notification("Nuevo mensaje", "Hola", "/chat/1");
        entity.withLocalization("{\"author_name\":\"Profesor2 Tpi\",\"group\":true}", "SYSTEM");

        UserNotificationDTO dto = UserNotificationDTO.from(entity, "MENSAJES");

        assertEquals("SYSTEM", dto.textSource());
        assertNotNull(dto.params());
        assertEquals("Profesor2 Tpi", dto.params().get("author_name"));
        assertEquals(Boolean.TRUE, dto.params().get("group"));
    }

    @Test
    void handlesNullOrInvalidParamsGracefully() {
        UserNotification entity = notification("Alerta", "Cuerpo", "/alert");
        entity.withLocalization("invalid-json", "CUSTOM");

        UserNotificationDTO dto = UserNotificationDTO.from(entity, "OTHER");

        assertEquals("CUSTOM", dto.textSource());
        assertNull(dto.params());
    }

    @Test
    void serializesAndDeserializesLocalizationFields() throws Exception {
        UserNotificationDTO original = new UserNotificationDTO(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Title",
                "Body",
                false,
                Instant.now(),
                "/target",
                "CHAT_MESSAGE_SENT",
                "MENSAJES",
                null,
                null,
                null,
                null,
                Map.of("author_name", "Profesor2 Tpi", "group", true),
                "SYSTEM"
        );

        String json = objectMapper.writeValueAsString(original);
        assertTrue(json.contains("\"notificationType\":\"CHAT_MESSAGE_SENT\""));
        assertTrue(json.contains("\"params\":{"));
        assertTrue(json.contains("\"author_name\":\"Profesor2 Tpi\""));
        assertTrue(json.contains("\"text_source\":\"SYSTEM\""));

        UserNotificationDTO deserialized = objectMapper.readValue(json, UserNotificationDTO.class);
        assertEquals(original.notificationType(), deserialized.notificationType());
        assertEquals(original.params(), deserialized.params());
        assertEquals(original.textSource(), deserialized.textSource());
    }

    private static UserNotification notification(final String title, final String body, final String targetUrl) {
        return NotificationFixtures.userNotification(UUID.randomUUID(), UUID.randomUUID(), title, body, false, Instant.now(),
                targetUrl);
    }
}
