package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesEventProjection;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Checks that the Sprint 2 sources (S7 7.5) only exist when their flag is on,
 * and that each one delegates to the shared ingestion with its own team.
 */
@Tag("unit")
class FlaggedSourceConsumersTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withBean(RawEnvelopeIngestor.class, () -> mock(RawEnvelopeIngestor.class))
            .withBean(LlmCredentialAuditIngestionHandler.class, () -> mock(LlmCredentialAuditIngestionHandler.class))
            .withBean(TransactionTemplate.class, () -> mock(TransactionTemplate.class))
            .withBean(StudentLivesEventProjection.class, () -> mock(StudentLivesEventProjection.class))
            .withUserConfiguration(EconomyTransactionConsumer.class, RoadmapEventConsumer.class,
                    LlmEventConsumer.class);

    @Test
    @DisplayName("Without flags no T07, T08 or T10 listener is created")
    void context_flagsOff_createsNoListener() {
        // GIVEN: no source flag is set

        // WHEN
        contextRunner.run(context -> {
            // THEN
            assertThat(context).doesNotHaveBean(EconomyTransactionConsumer.class);
            assertThat(context).doesNotHaveBean(RoadmapEventConsumer.class);
            assertThat(context).doesNotHaveBean(LlmEventConsumer.class);
        });
    }

    @Test
    @DisplayName("With the T07 flag only the llm.events listener is created")
    void context_t07FlagOn_createsOnlyLlmListener() {
        // GIVEN
        String flag = "ingestion.sources.t07.enabled=true";

        // WHEN
        contextRunner.withPropertyValues(flag).run(context -> {
            // THEN
            assertThat(context).hasSingleBean(LlmEventConsumer.class);
            assertThat(context).doesNotHaveBean(EconomyTransactionConsumer.class);
            assertThat(context).doesNotHaveBean(RoadmapEventConsumer.class);
        });
    }

    @Test
    @DisplayName("The T07 listener delegates with its team, consumer name and only the score event types")
    void onLlmEvent_delegatesWithT07AndScoreTypes() {
        // GIVEN
        RawEnvelopeIngestor ingestor = mock(RawEnvelopeIngestor.class);
        LlmCredentialAuditIngestionHandler credentialHandler = mock(LlmCredentialAuditIngestionHandler.class);
        TransactionTemplate transactionTemplate = runningTransactionTemplate();
        ConsumerRecord<String, String> record = new ConsumerRecord<>("llm.events", 0, 0L, "attempt-1", "{}");

        // WHEN
        new LlmEventConsumer(ingestor, credentialHandler, transactionTemplate).onLlmEvent(record);

        // THEN
        verify(credentialHandler).handleIfCredentialAudit(record);
        verify(transactionTemplate).executeWithoutResult(any());
        verify(ingestor).ingest(record, LlmEventConsumer.SOURCE_TEAM, LlmEventConsumer.CONSUMER_NAME,
                Set.of("SCORE_CALCULATED", "SCORE_DEFERRED"));
    }

    @Test
    @DisplayName("A credential audit event is not ingested as a score and opens no transaction around the handler")
    void onLlmEvent_credentialEvent_skipsScoreIngestion() {
        // GIVEN
        RawEnvelopeIngestor ingestor = mock(RawEnvelopeIngestor.class);
        LlmCredentialAuditIngestionHandler credentialHandler = mock(LlmCredentialAuditIngestionHandler.class);
        TransactionTemplate transactionTemplate = runningTransactionTemplate();
        ConsumerRecord<String, String> record = new ConsumerRecord<>("llm.events", 0, 0L, "credential-1", "{}");
        when(credentialHandler.handleIfCredentialAudit(record)).thenReturn(true);

        // WHEN
        new LlmEventConsumer(ingestor, credentialHandler, transactionTemplate).onLlmEvent(record);

        // THEN
        verify(ingestor, never()).ingest(any(), any(), any(), anySet());
        verify(transactionTemplate, never()).executeWithoutResult(any());
    }

    @Test
    @DisplayName("The listener is not transactional: the handler does its directory lookup before its own write")
    void onLlmEvent_declaration_isNotTransactional() throws NoSuchMethodException {
        // GIVEN
        Method listener = LlmEventConsumer.class.getMethod("onLlmEvent", ConsumerRecord.class);

        // WHEN
        boolean transactional = listener.isAnnotationPresent(Transactional.class);

        // THEN
        assertThat(transactional).isFalse();
    }

    @SuppressWarnings("unchecked")
    private static TransactionTemplate runningTransactionTemplate() {
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        doAnswer(invocation -> {
            Consumer<TransactionStatus> action = invocation.getArgument(0);
            action.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
        return transactionTemplate;
    }

    @Test
    @DisplayName("With the T08 flag only the accounting.events listener is created")
    void context_t08FlagOn_createsOnlyEconomyListener() {
        // GIVEN
        String flag = "ingestion.sources.t08.enabled=true";

        // WHEN
        contextRunner.withPropertyValues(flag).run(context -> {
            // THEN
            assertThat(context).hasSingleBean(EconomyTransactionConsumer.class);
            assertThat(context).doesNotHaveBean(RoadmapEventConsumer.class);
        });
    }

    @Test
    @DisplayName("With the T10 flag only the Roadmap listener is created")
    void context_t10FlagOn_createsOnlyRoadmapListener() {
        // GIVEN
        String flag = "ingestion.sources.t10.enabled=true";

        // WHEN
        contextRunner.withPropertyValues(flag).run(context -> {
            // THEN
            assertThat(context).hasSingleBean(RoadmapEventConsumer.class);
            assertThat(context).doesNotHaveBean(EconomyTransactionConsumer.class);
        });
    }

    @Test
    @DisplayName("The T08 listener delegates with its topic, consumer name and the lives projection")
    void onEconomyTransaction_delegatesWithT08AndLivesProjection() {
        // GIVEN
        RawEnvelopeIngestor ingestor = mock(RawEnvelopeIngestor.class);
        StudentLivesEventProjection projection = mock(StudentLivesEventProjection.class);
        ConsumerRecord<String, String> record = new ConsumerRecord<>("accounting.events", 0, 0L, "k", "{}");

        // WHEN
        new EconomyTransactionConsumer(ingestor, projection).onEconomyTransaction(record);

        // THEN
        verify(ingestor).ingest(record, EconomyTransactionConsumer.SOURCE_TEAM,
                EconomyTransactionConsumer.CONSUMER_NAME, projection);
    }

    @Test
    @DisplayName("The T10 listener delegates with its topic and consumer name")
    void onRoadmapEvent_delegatesWithT10() {
        // GIVEN
        RawEnvelopeIngestor ingestor = mock(RawEnvelopeIngestor.class);
        ConsumerRecord<String, String> record = new ConsumerRecord<>("roadmap.events", 0, 0L, "k", "{}");

        // WHEN
        new RoadmapEventConsumer(ingestor).onRoadmapEvent(record);

        // THEN
        verify(ingestor).ingest(record, RoadmapEventConsumer.SOURCE_TEAM, RoadmapEventConsumer.CONSUMER_NAME);
    }
}
