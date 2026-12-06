package com.utn.socialnotifications.notifications.benchmark;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.listener.UserLifecycleEventsListener;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.service.DefaultSecurityNotificationService;
import com.utn.socialnotifications.notifications.service.PasswordChangedEventHandler;
import com.utn.socialnotifications.notifications.service.StudentProfileProjectionService;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.Acknowledgment;

/**
 * Performance and SLA benchmark test for security notification processing.
 * Validates that end-to-end processing meets the SLA of &lt; 1s in &gt;= 95% of executions (P95 &lt; 1000ms).
 */
@DisplayName("T11 — Security Notification SLA Benchmark (<1s P95)")
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.AvoidInstantiatingObjectsInLoops"})
class SecurityNotificationSlaBenchmarkTest {

    private static final Logger LOGGER = LoggerFactory.getLogger(SecurityNotificationSlaBenchmarkTest.class);

    private static final int WARMUP_ITERATIONS = 25;
    private static final int BENCHMARK_ITERATIONS = 150;
    private static final double SLA_P95_MAX_MILLIS = 1000.0;

    private UserLifecycleEventsListener listener;
    private Acknowledgment acknowledgment;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        objectMapper.setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);

        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
        InAppChannel inAppChannel = mock(InAppChannel.class);
        ProcessedEventRepository processedEventRepository = mock(ProcessedEventRepository.class);
        StudentProfileProjectionService projectionService = mock(StudentProfileProjectionService.class);
        acknowledgment = mock(Acknowledgment.class);

        when(processedEventRepository.existsById(any(UUID.class))).thenReturn(false);
        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(outboxEventRepository.save(any(OutboxEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));

        NotificationTemplateEngine templateEngine = mock(NotificationTemplateEngine.class);
        when(templateEngine.render(any(), any())).thenReturn(RenderedNotification.success(
                "PASSWORD_CHANGED", "TPL_PASSWORD_CHANGED", 1, "Contraseña modificada",
                "Seguridad: tu contraseña fue modificada."));
        DefaultSecurityNotificationService securityService = new DefaultSecurityNotificationService(
                templateEngine,
                notificationRepository,
                outboxEventRepository,
                inAppChannel,
                objectMapper
        );

        PasswordChangedEventHandler handler = new PasswordChangedEventHandler(securityService);

        listener = new UserLifecycleEventsListener(
                objectMapper,
                processedEventRepository,
                handler,
                projectionService,
                mock(com.utn.socialnotifications.notifications.terms.TermsNotificationService.class),
                mock(com.utn.socialnotifications.chat.directory.global.DirectoryPersonSync.class)
        );
    }

    @Test
    @DisplayName("P95 latency of security notification processing must be strictly under 1000ms")
    void securityNotificationMeetsP95SlaUnderOneSecond() {
        // Warmup phase to allow JIT compilation and class loading
        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            listener.onUserEvent(generateEventJson(), acknowledgment);
        }

        // Benchmark phase
        List<Double> latenciesMillis = new ArrayList<>(BENCHMARK_ITERATIONS);

        for (int i = 0; i < BENCHMARK_ITERATIONS; i++) {
            String jsonPayload = generateEventJson();

            long startNano = System.nanoTime();
            listener.onUserEvent(jsonPayload, acknowledgment);
            long endNano = System.nanoTime();

            double elapsedMillis = (endNano - startNano) / 1_000_000.0;
            latenciesMillis.add(elapsedMillis);
        }

        Collections.sort(latenciesMillis);

        double min = latenciesMillis.get(0);
        double p50 = getPercentile(latenciesMillis, 50.0);
        double p90 = getPercentile(latenciesMillis, 90.0);
        double p95 = getPercentile(latenciesMillis, 95.0);
        double p99 = getPercentile(latenciesMillis, 99.0);
        double max = latenciesMillis.get(latenciesMillis.size() - 1);
        double mean = latenciesMillis.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);

        LOGGER.info("=== SLA Benchmark Results ({} iterations) ===", BENCHMARK_ITERATIONS);
        LOGGER.info("Min: {} ms | Mean: {} ms | P50: {} ms | P90: {} ms | P95: {} ms | P99: {} ms | Max: {} ms",
                String.format("%.2f", min),
                String.format("%.2f", mean),
                String.format("%.2f", p50),
                String.format("%.2f", p90),
                String.format("%.2f", p95),
                String.format("%.2f", p99),
                String.format("%.2f", max)
        );

        assertFalse(latenciesMillis.isEmpty(), "Benchmark must collect latencies");
        assertTrue(p95 < SLA_P95_MAX_MILLIS,
                String.format("P95 latency (%.2f ms) exceeded SLA limit of %.0f ms", p95, SLA_P95_MAX_MILLIS));
        assertTrue(p99 < SLA_P95_MAX_MILLIS,
                String.format("P99 latency (%.2f ms) exceeded SLA limit of %.0f ms", p99, SLA_P95_MAX_MILLIS));
    }

    private double getPercentile(List<Double> sortedList, double percentile) {
        int index = (int) Math.ceil((percentile / 100.0) * sortedList.size()) - 1;
        return sortedList.get(Math.max(0, Math.min(index, sortedList.size() - 1)));
    }

    private String generateEventJson() {
        return """
                {
                  "event_id": "%s",
                  "event_type": "PASSWORD-CHANGED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T12:00:00.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s",
                    "changed_at": "2026-09-27T12:00:00.100Z",
                    "trigger": "USER_CHANGE"
                  }
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());
    }
}
