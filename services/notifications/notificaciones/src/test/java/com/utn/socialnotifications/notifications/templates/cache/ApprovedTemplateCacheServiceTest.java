package com.utn.socialnotifications.notifications.templates.cache;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class ApprovedTemplateCacheServiceTest {

    private static final String EVENT = "DESAFIO_RECORDATORIO_24H";
    private static final String KEY = "notifications:templates:approved:" + EVENT;

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private final Duration ttl = Duration.ofHours(24);

    private final ApprovedTemplateCacheService cache = new ApprovedTemplateCacheService(
            redisTemplate, objectMapper, new ApprovedTemplateCacheProperties(ttl));

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    private static NotificationTemplate template() {
        return NotificationTemplate.builder()
                .templateId("TPL_A")
                .eventType(EVENT)
                .titleTemplate("Tu desafío vence pronto")
                .bodyTemplate("Hola {{nombre_usuario}}")
                .requiredVariables(List.of("nombre_usuario"))
                .fallbackValues(Map.of())
                .version(1)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(Instant.parse("2026-09-21T10:00:00Z"))
                .build();
    }

    private String json(final NotificationTemplate template) throws Exception {
        return objectMapper.writeValueAsString(CachedNotificationTemplate.from(template));
    }

    @Test
    void getReturnsCachedTemplateOnHit() throws Exception {
        when(valueOperations.get(KEY)).thenReturn(json(template()));

        Optional<NotificationTemplate> result = cache.get(EVENT);

        assertEquals(Optional.of(template()), result);
    }

    @Test
    void getReturnsEmptyOnMiss() {
        when(valueOperations.get(KEY)).thenReturn(null);

        assertTrue(cache.get(EVENT).isEmpty());
    }

    @Test
    void getReturnsEmptyAndSwallowsConnectionFailure() {
        when(valueOperations.get(KEY)).thenThrow(new RedisConnectionFailureException("down"));

        assertDoesNotThrow(() -> assertTrue(cache.get(EVENT).isEmpty()));
    }

    @Test
    void getReturnsEmptyOnCorruptEntry() {
        when(valueOperations.get(KEY)).thenReturn("not-json");

        assertTrue(cache.get(EVENT).isEmpty());
    }

    @Test
    void putWritesJsonWithConfiguredTtl() {
        cache.put(EVENT, template());

        verify(valueOperations).set(eq(KEY), anyString(), eq(ttl));
    }

    @Test
    void putSwallowsConnectionFailure() {
        doThrow(new QueryTimeoutException("timeout")).when(valueOperations).set(eq(KEY), anyString(), eq(ttl));

        assertDoesNotThrow(() -> cache.put(EVENT, template()));
    }

    @Test
    void evictDeletesTheKey() {
        cache.evict(EVENT);

        verify(redisTemplate).delete(KEY);
    }

    @Test
    void evictSwallowsConnectionFailure() {
        when(redisTemplate.delete(KEY)).thenThrow(new RedisConnectionFailureException("down"));

        assertDoesNotThrow(() -> cache.evict(EVENT));
    }
}
