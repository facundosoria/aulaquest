package ar.edu.utn.frc.tup.p4.community.integration.kafka.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

class OutboxRelayTest {

    private static final int BATCH_SIZE = 50;
    private static final int SEND_TIMEOUT_SECONDS = 1;

    private JdbcTemplate jdbcTemplate;
    private KafkaTemplate<String, String> kafkaTemplate;
    private OutboxRelay outboxRelay;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        kafkaTemplate = mock(KafkaTemplate.class);
        outboxRelay = new OutboxRelay(jdbcTemplate, kafkaTemplate);
        ReflectionTestUtils.setField(outboxRelay, "batchSize", BATCH_SIZE);
        ReflectionTestUtils.setField(outboxRelay, "sendTimeoutSeconds", SEND_TIMEOUT_SECONDS);
    }

    private OutboxEvent pendingEvent(final String topic, final String key) {
        return new OutboxEvent(UUID.randomUUID(), topic, key, "course.created",
                "{\"event_id\":\"" + UUID.randomUUID() + "\"}",
                UUID.randomUUID(), "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01", "request-123",
                OffsetDateTime.now(ZoneOffset.UTC), null);
    }

    private void stubPending(final List<OutboxEvent> events) {
        when(jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<OutboxEvent>>any(),
                anyInt()))
                .thenReturn(events);
    }

    @Test
    @DisplayName("Publica cada evento pendiente y lo marca como publicado")
    void publishesEachPendingEventAndStampsIt() {
        final OutboxEvent first = pendingEvent("courses.events", "k1");
        final OutboxEvent second = pendingEvent("challenges.events", "k2");
        stubPending(List.of(first, second));

        outboxRelay.publishPending();

        assertThat(sentRecords(2)).extracting(ProducerRecord::topic, ProducerRecord::key, ProducerRecord::value)
                .containsExactly(
                        tuple(first.topic(), first.messageKey(), first.payload()),
                        tuple(second.topic(), second.messageKey(), second.payload()));
        verify(jdbcTemplate).update(anyString(), eq(first.id()));
        verify(jdbcTemplate).update(anyString(), eq(second.id()));

        @SuppressWarnings({"unchecked", "rawtypes"})
        final ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                (ArgumentCaptor) ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, org.mockito.Mockito.times(2)).send(recordCaptor.capture());
        final ProducerRecord<String, String> firstRecord = recordCaptor.getAllValues().get(0);
        assertThat(new String(firstRecord.headers().lastHeader("organization_id").value(),
                java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(first.organizationId().toString());
        assertThat(new String(firstRecord.headers().lastHeader("traceparent").value(),
                java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(first.traceparent());
        assertThat(new String(firstRecord.headers().lastHeader("X-Request-Id").value(),
                java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(first.requestId());
    }

    @Test
    @DisplayName("Sin contexto de traza en la fila deriva X-Request-Id y traceparent del event_id, estables entre reintentos")
    void publishesThePlatformHeaders() {
        final OutboxEvent withTrace = pendingEvent("community.events", "k1");
        final OutboxEvent event = new OutboxEvent(withTrace.id(), withTrace.topic(), withTrace.messageKey(),
                withTrace.eventType(), withTrace.payload(), withTrace.organizationId(), null, null,
                withTrace.createdAt(), null);
        stubPending(List.of(event));

        outboxRelay.publishPending();

        final ProducerRecord<String, String> record = sentRecords(1).get(0);
        assertThat(header(record, OutboxRelay.HEADER_EVENT_ID)).isEqualTo(event.id().toString());
        assertThat(header(record, OutboxRelay.HEADER_EVENT_TYPE)).isEqualTo(event.eventType());
        assertThat(header(record, OutboxRelay.HEADER_REQUEST_ID)).isEqualTo(event.id().toString());
        final String hex = event.id().toString().replace("-", "");
        assertThat(header(record, OutboxRelay.HEADER_TRACEPARENT))
                .matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01")
                .isEqualTo("00-" + hex + "-" + hex.substring(16) + "-01");
        assertThat(header(record, OutboxRelay.HEADER_ORGANIZATION_ID)).isEqualTo(event.organizationId().toString());
        assertThat(OutboxRelay.toRecord(event).headers().toArray()).hasSize(5);
    }

    @SuppressWarnings("unchecked")
    private List<ProducerRecord<String, String>> sentRecords(final int expected) {
        final ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, times(expected)).send(captor.capture());
        return captor.getAllValues();
    }

    private static String header(final ProducerRecord<String, String> record, final String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("Consulta solo el lote configurado de eventos pendientes")
    void readsPendingEventsWithConfiguredBatchSize() {
        stubPending(List.of());

        outboxRelay.publishPending();

        final ArgumentCaptor<Object> batchCaptor = ArgumentCaptor.forClass(Object.class);
        verify(jdbcTemplate).query(
                anyString(),
                ArgumentMatchers.<RowMapper<OutboxEvent>>any(),
                batchCaptor.capture());

        assertThat(batchCaptor.getValue()).isEqualTo(BATCH_SIZE);
    }

    @Test
    @DisplayName("No publica ni marca nada cuando no hay eventos pendientes")
    void doesNothingWhenThereAreNoPendingEvents() {
        stubPending(List.of());

        outboxRelay.publishPending();

        verifyNoInteractions(kafkaTemplate);
        verify(jdbcTemplate, never()).update(anyString(), any(Object.class));
    }

    @Test
    @DisplayName("Cuando un evento falla en Kafka, no lo marca pero sigue con los demas eventos del lote")
    @SuppressWarnings("unchecked")
    void continuesBatchWhenSingleEventFails() {
        final OutboxEvent first = pendingEvent("courses.events", "k1");
        final OutboxEvent failing = pendingEvent("challenges.events", "k2");
        final OutboxEvent third = pendingEvent("users.events", "k3");
        stubPending(List.of(first, failing, third));

        final CompletableFuture futureFailed = new CompletableFuture<>();
        futureFailed.completeExceptionally(new RuntimeException("Kafka delivery timeout"));
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, String>>argThat(
                record -> failing.messageKey().equals(record.key()))))
                .thenReturn(futureFailed);

        outboxRelay.publishPending();

        assertThat(sentRecords(3)).extracting(ProducerRecord::key)
                .containsExactly(first.messageKey(), failing.messageKey(), third.messageKey());

        verify(jdbcTemplate).update(anyString(), eq(first.id()));
        verify(jdbcTemplate, never()).update(anyString(), eq(failing.id()));
        verify(jdbcTemplate).update(anyString(), eq(third.id()));
    }

    private void stubSend(final OutboxEvent event, final CompletableFuture<SendResult<String, String>> future) {
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, String>>argThat(
                record -> record != null
                        && event.id().toString().equals(header(record, OutboxRelay.HEADER_EVENT_ID)))))
                .thenReturn(future);
    }

    @Test
    @DisplayName("Con un broker que no responde, el lote dura un solo timeout y solo marca lo confirmado")
    void batchLastsOneTimeoutWhenBrokerDoesNotAnswer() {
        final OutboxEvent confirmedFirst = pendingEvent("courses.events", "k1");
        final OutboxEvent hungSecond = pendingEvent("courses.events", "k2");
        final OutboxEvent hungThird = pendingEvent("courses.events", "k3");
        final OutboxEvent hungFourth = pendingEvent("courses.events", "k4");
        final OutboxEvent confirmedLast = pendingEvent("courses.events", "k5");
        stubPending(List.of(confirmedFirst, hungSecond, hungThird, hungFourth, confirmedLast));
        stubSend(confirmedFirst, CompletableFuture.completedFuture(null));
        stubSend(hungSecond, new CompletableFuture<>());
        stubSend(hungThird, new CompletableFuture<>());
        stubSend(hungFourth, new CompletableFuture<>());
        stubSend(confirmedLast, CompletableFuture.completedFuture(null));

        final long startedAt = System.nanoTime();
        outboxRelay.publishPending();
        final Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);

        assertThat(elapsed).isLessThan(Duration.ofSeconds(2L * SEND_TIMEOUT_SECONDS));
        assertThat(sentRecords(5)).hasSize(5);
        verify(jdbcTemplate).update(anyString(), eq(confirmedFirst.id()));
        verify(jdbcTemplate).update(anyString(), eq(confirmedLast.id()));
        verify(jdbcTemplate, never()).update(anyString(), eq(hungSecond.id()));
        verify(jdbcTemplate, never()).update(anyString(), eq(hungThird.id()));
        verify(jdbcTemplate, never()).update(anyString(), eq(hungFourth.id()));
    }

    @Test
    @DisplayName("Si send() bloquea mas que el timeout, no envia el resto y marca solo lo ya confirmado")
    void stopsSendingOnceTheDeadlineHasPassed() {
        final OutboxEvent first = pendingEvent("courses.events", "k1");
        final OutboxEvent second = pendingEvent("courses.events", "k2");
        final OutboxEvent third = pendingEvent("courses.events", "k3");
        stubPending(List.of(first, second, third));
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, String>>any())).thenAnswer(invocation -> {
            TimeUnit.MILLISECONDS.sleep(SEND_TIMEOUT_SECONDS * 1000L + 200L);
            return CompletableFuture.completedFuture(null);
        });

        outboxRelay.publishPending();

        assertThat(sentRecords(1)).extracting(ProducerRecord::key).containsExactly(first.messageKey());
        verify(jdbcTemplate).update(anyString(), eq(first.id()));
        verify(jdbcTemplate, never()).update(anyString(), eq(second.id()));
        verify(jdbcTemplate, never()).update(anyString(), eq(third.id()));
    }

    @Test
    @DisplayName("Si un evento falla, los siguientes de la misma key no se marcan aunque se hayan confirmado")
    void doesNotMarkLaterEventsOfAKeyWhoseEarlierEventFailed() {
        final OutboxEvent failing = pendingEvent("users.events", "same-key");
        final OutboxEvent sameKeyLater = pendingEvent("users.events", "same-key");
        final OutboxEvent otherKey = pendingEvent("users.events", "other-key");
        stubPending(List.of(failing, sameKeyLater, otherKey));
        final CompletableFuture<SendResult<String, String>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new RuntimeException("Kafka delivery timeout"));
        stubSend(failing, failed);
        stubSend(sameKeyLater, CompletableFuture.completedFuture(null));
        stubSend(otherKey, CompletableFuture.completedFuture(null));

        outboxRelay.publishPending();

        verify(jdbcTemplate, never()).update(anyString(), eq(failing.id()));
        verify(jdbcTemplate, never()).update(anyString(), eq(sameKeyLater.id()));
        verify(jdbcTemplate).update(anyString(), eq(otherKey.id()));
    }
}
