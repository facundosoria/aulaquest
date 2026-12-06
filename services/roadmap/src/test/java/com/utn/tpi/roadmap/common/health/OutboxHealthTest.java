package com.utn.tpi.roadmap.common.health;

import com.utn.tpi.roadmap.events.outbox.OutboxMetrics;
import com.utn.tpi.roadmap.events.outbox.OutboxProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Tests the health policy independently of how the global outbox snapshot is obtained. */
class OutboxHealthTest {

    private static final Duration PENDING_AGE_THRESHOLD = Duration.ofMinutes(10);

    private static final String TOPIC = "roadmap.events";

    private final OutboxMetrics metrics = mock(OutboxMetrics.class);

    private OutboxProperties properties;

    @BeforeEach
    void setUp() {
        properties = new OutboxProperties(3000L, 5, 50, Duration.ofSeconds(10),
                Duration.ofSeconds(3), Duration.ofMinutes(5), PENDING_AGE_THRESHOLD);
    }

    @Test
    void kafkaDisabledIsANoopAndDoesNotQueryTheOutbox() {
        Health health = new OutboxHealthIndicator(metrics, properties, false, "").health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("kafkaEnabled", false);
        verifyNoInteractions(metrics);
    }

    @Test
    void emptyRoadmapTopicIsReportedAsOutOfService() {
        stubHealthyOutbox();

        Health health = new OutboxHealthIndicator(metrics, properties, true, "  ").health();

        assertThat(health.getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        assertThat(health.getDetails()).containsEntry("topicConfigured", false)
                .containsEntry("reason", "roadmap-topic-not-configured");
    }

    @Test
    void failedEventsDegradeTheHealth() {
        when(metrics.capture()).thenReturn(new OutboxMetrics.OutboxSnapshot(1, 1, 1, 2, Duration.ZERO));

        Health health = new OutboxHealthIndicator(metrics, properties, true, TOPIC).health();

        assertThat(health.getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        assertThat(health.getDetails()).containsEntry("processing", 1L)
                .containsEntry("expiredProcessing", 1L).containsEntry("failed", 2L)
                .containsEntry("reason", "failed-outbox-events");
    }

    @Test
    void oldPendingBacklogDegradesTheHealth() {
        when(metrics.capture()).thenReturn(new OutboxMetrics.OutboxSnapshot(3, 0, 0, 0,
                PENDING_AGE_THRESHOLD.plusSeconds(30)));

        Health health = new OutboxHealthIndicator(metrics, properties, true, TOPIC).health();

        assertThat(health.getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        assertThat(health.getDetails()).containsEntry("reason", "pending-outbox-age-exceeded")
                .containsEntry("pending", 3L);
    }

    @Test
    void healthyOutboxIsUp() {
        stubHealthyOutbox();

        Health health = new OutboxHealthIndicator(metrics, properties, true, TOPIC).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("topicConfigured", true)
                .containsEntry("processing", 0L).containsEntry("expiredProcessing", 0L)
                .containsEntry("failed", 0L).containsKey("oldestPendingAgeSeconds");
    }

    private void stubHealthyOutbox() {
        when(metrics.capture()).thenReturn(new OutboxMetrics.OutboxSnapshot(0, 0, 0, 0, Duration.ZERO));
    }
}
