package ar.edu.utn.frc.tup.p4.community.integration.kafka.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class OutboxPurgeJobTest {

    private static final Instant NOW = Instant.parse("2026-10-23T12:00:00Z");
    private static final Duration RETENTION = Duration.ofDays(7);
    private static final int BATCH_SIZE = 500;

    private JdbcTemplate jdbcTemplate;
    private OutboxPurgeJob job;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        job = new OutboxPurgeJob(jdbcTemplate, Clock.fixed(NOW, ZoneOffset.UTC), RETENTION, BATCH_SIZE);
    }

    @Test
    @DisplayName("Borra como maximo un lote de eventos publicados anteriores a la retencion")
    void deletesOneBoundedBatchOfPublishedEventsOlderThanTheRetention() {
        when(jdbcTemplate.update(anyString(), eq(OffsetDateTime.ofInstant(NOW.minus(RETENTION), ZoneOffset.UTC)),
                eq(BATCH_SIZE))).thenReturn(BATCH_SIZE);

        job.purgePublished();

        final ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).update(sql.capture(),
                eq(OffsetDateTime.ofInstant(NOW.minus(RETENTION), ZoneOffset.UTC)), eq(BATCH_SIZE));
        assertThat(sql.getValue())
                .contains("DELETE FROM outbox_events")
                .contains("published_at IS NOT NULL")
                .contains("published_at < ?")
                .contains("LIMIT ?")
                .contains("SKIP LOCKED");
    }

    @Test
    @DisplayName("Cuando no hay nada que borrar termina sin error")
    void doesNothingWhenThereIsNothingToDelete() {
        when(jdbcTemplate.update(anyString(), org.mockito.ArgumentMatchers.<Object>any(), anyInt())).thenReturn(0);

        job.purgePublished();

        verify(jdbcTemplate).update(anyString(), org.mockito.ArgumentMatchers.<Object>any(), anyInt());
    }
}
