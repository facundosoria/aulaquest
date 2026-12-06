package com.utn.socialnotifications.notifications.templates.cache;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * G02-T12 bounded load test for G02-T10: cache hits are served without any database round trip,
 * within a generous time budget for the in-memory path.
 */
@SuppressWarnings("PMD.CommentSize")
class CachedApprovedTemplateResolverPerformanceTest {

    private static final String EVENT = "DESAFIO_RECORDATORIO_24H";
    private static final int ITERATIONS = 5000;
    private static final long BUDGET_MS = 2500;

    private final ApprovedTemplateCacheService cache = mock(ApprovedTemplateCacheService.class);
    private final NotificationTemplateRepository repository = mock(NotificationTemplateRepository.class);
    private final CachedApprovedTemplateResolver resolver =
            new CachedApprovedTemplateResolver(cache, repository, new SimpleMeterRegistry());

    private static NotificationTemplate template() {
        return NotificationTemplate.builder()
                .templateId("TPL_PERF")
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

    @Test
    void cacheHitsAreServedWithoutDatabaseRoundTripsWithinBudget() {
        when(cache.get(EVENT)).thenReturn(Optional.of(template()));

        // Warm up JIT and mock call-sites before timing
        for (int i = 0; i < 500; i++) {
            resolver.findApproved(EVENT);
        }

        long start = System.nanoTime();
        for (int i = 0; i < ITERATIONS; i++) {
            resolver.findApproved(EVENT);
        }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        verify(repository, never()).findApprovedByEventType(any());
        assertTrue(elapsedMs < BUDGET_MS,
                "Cache-hit resolution took " + elapsedMs + " ms for " + ITERATIONS + " iterations");
    }
}
