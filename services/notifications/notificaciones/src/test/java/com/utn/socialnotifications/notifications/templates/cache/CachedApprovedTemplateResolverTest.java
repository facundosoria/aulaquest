package com.utn.socialnotifications.notifications.templates.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CachedApprovedTemplateResolverTest {

    private static final String EVENT = "DESAFIO_RECORDATORIO_24H";

    private final ApprovedTemplateCacheService cache = mock(ApprovedTemplateCacheService.class);
    private final NotificationTemplateRepository repository = mock(NotificationTemplateRepository.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final CachedApprovedTemplateResolver resolver =
            new CachedApprovedTemplateResolver(cache, repository, meterRegistry);

    private static NotificationTemplate template() {
        return NotificationTemplate.builder()
                .templateId("TPL_A")
                .eventType(EVENT)
                .titleTemplate("Título")
                .bodyTemplate("Hola {{nombre_usuario}}")
                .requiredVariables(List.of("nombre_usuario"))
                .fallbackValues(Map.of())
                .version(1)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(Instant.parse("2026-09-21T10:00:00Z"))
                .build();
    }

    private double metric(final String result) {
        Counter counter = meterRegistry.find("notifications.templates.cache").tag("result", result).counter();
        return counter == null ? 0.0 : counter.count();
    }

    @Test
    void returnsCachedTemplateWithoutHittingTheRepository() {
        NotificationTemplate cached = template();
        when(cache.get(EVENT)).thenReturn(Optional.of(cached));

        Optional<NotificationTemplate> result = resolver.findApproved(EVENT);

        assertEquals(Optional.of(cached), result);
        verify(repository, never()).findApprovedByEventType(any());
        assertEquals(1.0, metric("hit"));
        assertEquals(0.0, metric("miss"));
    }

    @Test
    void fallsBackToTheRepositoryAndRepopulatesOnMiss() {
        NotificationTemplate fromDb = template();
        when(cache.get(EVENT)).thenReturn(Optional.empty());
        when(repository.findApprovedByEventType(EVENT)).thenReturn(Optional.of(fromDb));

        Optional<NotificationTemplate> result = resolver.findApproved(EVENT);

        assertEquals(Optional.of(fromDb), result);
        verify(cache).put(EVENT, fromDb);
        assertEquals(1.0, metric("miss"));
    }

    @Test
    void returnsEmptyAndDoesNotCacheWhenThereIsNoApprovedTemplate() {
        when(cache.get(EVENT)).thenReturn(Optional.empty());
        when(repository.findApprovedByEventType(EVENT)).thenReturn(Optional.empty());

        assertTrue(resolver.findApproved(EVENT).isEmpty());

        verify(cache, never()).put(any(), any());
    }
}
