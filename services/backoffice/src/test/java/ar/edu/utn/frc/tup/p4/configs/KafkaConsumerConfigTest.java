package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionFailureRecoverer;
import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionSourceCatalog;
import ar.edu.utn.frc.tup.p4.reporting.consumers.KafkaOrganizationResolver;
import ar.edu.utn.frc.tup.p4.reporting.exceptions.DeadLetterPublishException;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.mock.env.MockEnvironment;

import java.sql.SQLException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * What the listeners do when they throw: retry, then the Dead Letter Topic of
 * the source topic plus the ingestion_failure row, and never a silent skip.
 */
@Tag("unit")
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
@DisplayName("KafkaConsumerConfig: failure handling of the listeners")
class KafkaConsumerConfigTest {

    private static final String TOPIC = "courses.events";

    private static final String EMAIL = "alumno@example.com";

    private static final String TOKEN = "sk-live-0123456789";

    @Mock
    private DeadLetterPublisher deadLetterPublisher;

    @Mock
    private IngestionFailureRecoverer failureRecoverer;

    @Mock
    private Consumer<?, ?> consumer;

    @Mock
    private MessageListenerContainer container;

    // A constraint violation of the JDBC driver quotes the row it rejected.
    private static Exception sensitiveFailure() {
        SQLException sql = new SQLException("duplicate key value violates unique constraint: Key (email, token)=("
                + EMAIL + ", " + TOKEN + ") already exists", "23505");
        return new ListenerExecutionFailedException("Listener failed",
                new DataIntegrityViolationException("could not execute statement [" + EMAIL + "]", sql));
    }

    private CommonErrorHandler handlerWithRetries(IngestionFailureRecoverer recoverer, int retries) {
        return new KafkaConsumerConfig().kafkaErrorHandler(deadLetterPublisher, recoverer, new MockEnvironment()
                .withProperty("ingestion.listener.retry.max-retries", String.valueOf(retries))
                .withProperty("ingestion.listener.retry.interval-ms", "1"));
    }

    @Test
    @DisplayName("deadLetterRecoverer: sends the raw record to the DLT of its topic with the failure class as reason")
    void deadLetterRecoverer_failedRecord_publishesItToItsTopicDlt() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 7L, "key-1", "{\"event_id\":\"e-1\"}");
        ConsumerRecordRecoverer recoverer = KafkaConsumerConfig.deadLetterRecoverer(deadLetterPublisher);

        // WHEN
        recoverer.accept(record, new IllegalStateException("database is down"));

        // THEN
        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(deadLetterPublisher).publish(
                eq(TOPIC),
                eq("key-1"),
                eq("{\"event_id\":\"e-1\"}"),
                reason.capture());
        assertThat(reason.getValue()).isEqualTo("listener-failed: IllegalStateException");
    }

    @Test
    @DisplayName("deadLetterRecoverer: names the innermost cause of a wrapped listener error, not the wrapper")
    void deadLetterRecoverer_wrappedFailure_reasonNamesTheCause() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 1L, null, "{}");
        Exception wrapped = new ListenerExecutionFailedException("Listener failed",
                new IllegalStateException("outer", new IllegalArgumentException("bad row")));

        // WHEN
        KafkaConsumerConfig.deadLetterRecoverer(deadLetterPublisher).accept(record, wrapped);

        // THEN: a record without key still travels, with a null key
        verify(deadLetterPublisher).publish(
                eq(TOPIC), isNull(),
                eq("{}"),
                eq("listener-failed: IllegalArgumentException"));
    }

    @Test
    @DisplayName("deadLetterRecoverer: a SQL failure that quotes an email and a token leaves only its class and SQLState")
    void deadLetterRecoverer_sensitiveSqlFailure_reasonCarriesNoValueOfTheRow() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 1L, "k", "{}");

        // WHEN
        KafkaConsumerConfig.deadLetterRecoverer(deadLetterPublisher).accept(record, sensitiveFailure());

        // THEN
        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(deadLetterPublisher).publish(anyString(), anyString(), anyString(), reason.capture());
        assertThat(reason.getValue()).isEqualTo("listener-failed: SQLException (SQLState 23505)")
                .doesNotContain(EMAIL, TOKEN, "Key (");
    }

    @Test
    @DisplayName("deadLetterRecoverer: cuts a long diagnostic to the header limit")
    void deadLetterRecoverer_longDiagnostic_reasonIsCut() {
        // GIVEN: a JSON path of many fields makes the diagnostic longer than the limit
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 1L, "k", "{}");
        JsonMappingException failure = JsonMappingException.from((JsonParser) null, "x");
        for (int field = 0; field < 40; field++) {
            failure.prependPath(new Object(), "payload_field_" + field);
        }

        // WHEN
        KafkaConsumerConfig.deadLetterRecoverer(deadLetterPublisher).accept(record, failure);

        // THEN
        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(deadLetterPublisher).publish(anyString(), anyString(), anyString(), reason.capture());
        assertThat(reason.getValue()).hasSize(KafkaConsumerConfig.REASON_MAX_LENGTH)
                .startsWith("listener-failed: JsonMappingException at payload_field_39.");
    }

    @Test
    @DisplayName("deadLetterRecoverer: a record with no value (tombstone) is sent with a null value")
    void deadLetterRecoverer_recordWithoutValue_publishesNullValue() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 1L, "k", null);

        // WHEN
        KafkaConsumerConfig.deadLetterRecoverer(deadLetterPublisher)
                .accept(record, new IllegalStateException("boom"));

        // THEN
        verify(deadLetterPublisher).publish(anyString(), anyString(), isNull(), anyString());
    }

    @Test
    @DisplayName("deadLetterRecoverer: when the DLT send fails, the error reaches the container so the record is retried")
    void deadLetterRecoverer_dltSendFails_propagatesTheFailure() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 1L, "k", "{}");
        doThrow(new DeadLetterPublishException(TOPIC + ".DLT", new IllegalStateException("broker down")))
                .when(deadLetterPublisher).publish(anyString(), anyString(), anyString(), anyString());

        // WHEN / THEN
        assertThatThrownBy(() -> KafkaConsumerConfig.deadLetterRecoverer(deadLetterPublisher)
                .accept(record, new IllegalStateException("boom")))
                .isInstanceOf(DeadLetterPublishException.class);
    }

    @Test
    @DisplayName("kafkaErrorHandler: redelivers the record the configured times, then DLT first and failure row after")
    void kafkaErrorHandler_failingRecord_isRetriedThenDeadLetteredAndRecorded() {
        // GIVEN: two retries with a 1 ms pause, so the test does not sleep
        CommonErrorHandler handler = handlerWithRetries(failureRecoverer, 2);
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 3L, "k", "{}");
        Exception failure = new IllegalStateException("database is down");

        // WHEN: the first delivery and the first retry ask the container to redeliver the record
        assertThatThrownBy(() -> handler.handleRemaining(failure, List.of(record), consumer, container))
                .hasMessageContaining("Record in retry");
        assertThatThrownBy(() -> handler.handleRemaining(failure, List.of(record), consumer, container))
                .hasMessageContaining("Record in retry");
        verify(deadLetterPublisher, never()).publish(anyString(), anyString(), anyString(), anyString());

        // THEN: the third delivery ends the retries; the record is on the DLT once, then recorded
        handler.handleRemaining(failure, List.of(record), consumer, container);
        InOrder order = inOrder(deadLetterPublisher, failureRecoverer);
        order.verify(deadLetterPublisher).publish(eq(TOPIC), eq("k"), eq("{}"), any());
        order.verify(failureRecoverer).recordDeadLettered(record, failure);
        verify(failureRecoverer).failedDelivery(record, failure, 3);
    }

    @Test
    @DisplayName("kafkaErrorHandler: a record of a source filtered by type is never copied to the DLT, only recorded")
    void kafkaErrorHandler_typeFilteredSource_isRecordedWithoutTheDlt() {
        // GIVEN: llm.events shares its topic with transcripts, and its DLT belongs to another team
        CommonErrorHandler handler = handlerWithRetries(failureRecoverer, 0);
        ConsumerRecord<String, String> record = new ConsumerRecord<>("llm.events", 0, 6L, "k", "{\"event_id\":\"e-1\"}");
        Exception failure = new IllegalStateException("database is down");
        when(failureRecoverer.isTypeFiltered(record)).thenReturn(true);

        // WHEN: the retries are over
        handler.handleRemaining(failure, List.of(record), consumer, container);

        // THEN: the failure row is written (not dead-lettered) and nothing reaches the DLT
        verify(failureRecoverer).accept(record, failure);
        verify(failureRecoverer, never()).recordDeadLettered(any(), any());
        verifyNoInteractions(deadLetterPublisher);
    }

    @Test
    @DisplayName("kafkaErrorHandler: when the DLT fails the record is redelivered and not recorded, then recovered later")
    void kafkaErrorHandler_dltFails_redeliversWithoutLosingTheRecord() {
        // GIVEN: no retries, and a DLT that is down for the first attempt only
        CommonErrorHandler handler = handlerWithRetries(failureRecoverer, 0);
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 4L, "k", "{}");
        Exception failure = new IllegalStateException("database is down");
        doThrow(new DeadLetterPublishException(TOPIC + ".DLT", new IllegalStateException("broker down")))
                .doNothing()
                .when(deadLetterPublisher).publish(anyString(), anyString(), anyString(), anyString());

        // WHEN: the DLT send fails, so the container must seek back to the record
        assertThatThrownBy(() -> handler.handleRemaining(failure, List.of(record), consumer, container))
                .isNotNull();
        verify(failureRecoverer, never()).recordDeadLettered(any(), any());

        // THEN: the redelivery reaches the DLT and only then is the failure recorded
        handler.handleRemaining(failure, List.of(record), consumer, container);
        verify(failureRecoverer).recordDeadLettered(record, failure);
    }

    @Test
    @DisplayName("kafkaErrorHandler: neither the DLT header nor the logs carry the email or token of a SQL failure")
    void kafkaErrorHandler_sensitiveFailure_isNotInHeaderNorLogs(CapturedOutput output,
            @Mock IngestionSourceCatalog catalog, @Mock IngestionRecorder recorder,
            @Mock KafkaOrganizationResolver resolver) {
        // GIVEN: the real recoverer, which writes the log lines, and one retry before the DLT
        IngestionFailureRecoverer recoverer = new IngestionFailureRecoverer(catalog, recorder,
                new ObjectMapper(), resolver, "tema-12-backoffice-group");
        CommonErrorHandler handler = handlerWithRetries(recoverer, 1);
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 5L, "k", "{}");
        Exception failure = sensitiveFailure();

        // WHEN
        assertThatThrownBy(() -> handler.handleRemaining(failure, List.of(record), consumer, container))
                .hasMessageContaining("Record in retry");
        handler.handleRemaining(failure, List.of(record), consumer, container);

        // THEN
        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("k"), eq("{}"), reason.capture());
        assertThat(reason.getValue()).doesNotContain(EMAIL, TOKEN);
        assertThat(output.getAll())
                .contains("Delivery 1 of courses.events record", "Dead-lettered courses.events record",
                        "SQLState 23505")
                .doesNotContain(EMAIL, TOKEN);
    }
}
