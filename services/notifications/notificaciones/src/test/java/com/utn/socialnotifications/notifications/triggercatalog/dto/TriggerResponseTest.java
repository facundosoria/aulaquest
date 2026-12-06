package com.utn.socialnotifications.notifications.triggercatalog.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerCatalog;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TriggerResponseTest {

    private static final String TRIGGER_ID = "SECURITY_PASSWORD_CHANGED";
    private static final String TRIGGER_NAME = "Security Password Changed";
    private static final String TEMPLATE_ID = "TPL_PASSWORD_CHANGED";
    private static final String ADMIN_ID = "11111111-1111-4111-8111-111111111111";
    private static final Instant NOW = Instant.parse("2026-10-01T12:00:00Z");

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    }

    @Test
    void mapsFromCacheEntryWithSystemRequiredTrue() {
        TriggerCatalogCacheEntry entry = new TriggerCatalogCacheEntry(
                TRIGGER_ID, TRIGGER_NAME, TEMPLATE_ID,
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, true,
                ADMIN_ID, NOW);

        TriggerResponse response = TriggerResponse.from(entry);

        assertEquals(TRIGGER_ID, response.triggerId());
        assertEquals(TRIGGER_NAME, response.triggerName());
        assertEquals(TEMPLATE_ID, response.templateId());
        assertEquals(TriggerStatus.ACTIVO, response.status());
        assertEquals(TriggerChannel.IN_APP, response.channel());
        assertTrue(response.systemRequired());
        assertEquals(ADMIN_ID, response.updatedByAdminId());
        assertEquals(NOW, response.updatedAt());
    }

    @Test
    void mapsFromCacheEntryWithSystemRequiredFalse() {
        TriggerCatalogCacheEntry entry = new TriggerCatalogCacheEntry(
                TRIGGER_ID, TRIGGER_NAME, TEMPLATE_ID,
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, false,
                ADMIN_ID, NOW);

        TriggerResponse response = TriggerResponse.from(entry);

        assertFalse(response.systemRequired());
    }

    @Test
    void mapsFromTriggerCatalogEntityWithSystemRequiredTrue() {
        TriggerCatalog entity = new TriggerCatalog(
                UUID.randomUUID(), TRIGGER_ID, TRIGGER_NAME, TEMPLATE_ID,
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, ADMIN_ID,
                NOW, NOW, true, 0L);

        TriggerResponse response = TriggerResponse.from(entity);

        assertEquals(TRIGGER_ID, response.triggerId());
        assertEquals(TRIGGER_NAME, response.triggerName());
        assertEquals(TEMPLATE_ID, response.templateId());
        assertEquals(TriggerStatus.ACTIVO, response.status());
        assertEquals(TriggerChannel.IN_APP, response.channel());
        assertTrue(response.systemRequired());
        assertEquals(ADMIN_ID, response.updatedByAdminId());
        assertEquals(NOW, response.updatedAt());
    }

    @Test
    void mapsFromTriggerCatalogEntityWithSystemRequiredFalse() {
        TriggerCatalog entity = new TriggerCatalog(
                UUID.randomUUID(), TRIGGER_ID, TRIGGER_NAME, TEMPLATE_ID,
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, ADMIN_ID,
                NOW, NOW, false, 0L);

        TriggerResponse response = TriggerResponse.from(entity);

        assertFalse(response.systemRequired());
    }

    @Test
    void legacyConstructorDefaultsSystemRequiredToFalse() {
        TriggerResponse response = new TriggerResponse(
                TRIGGER_ID, TRIGGER_NAME, TEMPLATE_ID,
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP,
                ADMIN_ID, NOW);

        assertFalse(response.systemRequired());
    }

    @Test
    void serializesSnakeCaseSystemRequiredInJson() throws Exception {
        TriggerResponse response = new TriggerResponse(
                TRIGGER_ID, TRIGGER_NAME, TEMPLATE_ID,
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, true,
                ADMIN_ID, NOW);

        String json = objectMapper.writeValueAsString(response);

        assertTrue(json.contains("\"system_required\":true"), "JSON must contain snake_case system_required:true");
    }
}
