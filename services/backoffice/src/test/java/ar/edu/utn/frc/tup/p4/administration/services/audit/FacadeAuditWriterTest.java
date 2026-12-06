package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.TransactionSystemException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Tests the independent fail-loud-open boundary after remote mutations. */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("Facade audit writer")
class FacadeAuditWriterTest {

    /** Failure metric defined by the audit design. */
    private static final String FAILURE_COUNTER = "backoffice_audit_write_failures_total";

    /** Sensitive sentinel which must never appear in logs. */
    private static final String SECRET = "private-payload-and-database-secret";

    /** Recorder participating in the short local transaction. */
    @Mock
    private AuditRecorder recorder;

    /** Transaction lifecycle boundary. */
    @Mock
    private PlatformTransactionManager transactionManager;

    /** Local transaction status. */
    @Mock
    private TransactionStatus status;

    /** Failure metrics registry. */
    @Mock
    private MeterRegistry meterRegistry;

    /** Counter returned only on storage failures. */
    @Mock
    private Counter failureCounter;

    /** Component under test. */
    @InjectMocks
    private FacadeAuditWriter writer;

    /** Verifies the write completes in an independent read-write transaction. */
    @Test
    @DisplayName("Successful writes commit in a REQUIRES_NEW transaction")
    void write_success_recordsAndCommitsRequiresNew() {
        // GIVEN
        AuditRecord record = record();
        when(transactionManager.getTransaction(any())).thenReturn(status);
        // WHEN
        writer.write(record);
        // THEN
        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        InOrder order = inOrder(transactionManager, recorder);
        order.verify(transactionManager).getTransaction(definition.capture());
        order.verify(recorder).record(record);
        order.verify(transactionManager).commit(status);
        assertEquals(TransactionDefinition.PROPAGATION_REQUIRES_NEW, definition.getValue().getPropagationBehavior());
        assertFalse(definition.getValue().isReadOnly());
        verify(transactionManager, never()).rollback(any());
        verifyNoInteractions(meterRegistry);
    }

    /** Verifies rollback, safe diagnostics and the event-tagged counter. */
    @Test
    @DisplayName("Storage failures roll back and emit only safe error diagnostics")
    void write_dataAccessFailure_swallowsCountsAndLogsSafely() {
        // GIVEN
        AuditRecord record = record();
        when(transactionManager.getTransaction(any())).thenReturn(status);
        doThrow(new DataAccessResourceFailureException(SECRET)).when(recorder).record(record);
        stubCounter(record);
        Logger logger = (Logger) LoggerFactory.getLogger(FacadeAuditWriter.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // WHEN
            assertDoesNotThrow(() -> writer.write(record));
            // THEN
            verify(transactionManager).rollback(status);
            verify(transactionManager, never()).commit(any());
            verify(failureCounter).increment();
            assertEquals(1, logs.list.size());
            ILoggingEvent event = logs.list.getFirst();
            assertEquals(Level.ERROR, event.getLevel());
            assertEquals("Audit write failed: event_type=LLM_MODEL_CREATED entity_key=openai/evaluator@v1",
                    event.getFormattedMessage());
            assertNull(event.getThrowableProxy());
            assertFalse(event.getFormattedMessage().contains(SECRET));
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }
    }

    /** Verifies delayed flush failures at transaction completion are caught. */
    @Test
    @DisplayName("Commit-time database failures are also swallowed and counted")
    void write_commitDataAccessFailure_swallowsAndCounts() {
        // GIVEN
        AuditRecord record = record();
        when(transactionManager.getTransaction(any())).thenReturn(status);
        doThrow(new DataAccessResourceFailureException(SECRET)).when(transactionManager).commit(status);
        stubCounter(record);
        // WHEN
        assertDoesNotThrow(() -> writer.write(record));
        // THEN
        verify(recorder).record(record);
        verify(failureCounter).increment();
    }

    /** Verifies inability to start the local transaction remains fail-open. */
    @Test
    @DisplayName("Database failures while opening the transaction are counted")
    void write_beginDataAccessFailure_swallowsAndCounts() {
        // GIVEN
        AuditRecord record = record();
        when(transactionManager.getTransaction(any())).thenThrow(new DataAccessResourceFailureException(SECRET));
        stubCounter(record);
        // WHEN
        assertDoesNotThrow(() -> writer.write(record));
        // THEN
        verifyNoInteractions(recorder);
        verify(failureCounter).increment();
    }

    /** Verifies transaction-manager failures remain fail-open without leaking secrets. */
    @Test
    @DisplayName("Transaction system failures swallow safely and count the failure")
    void write_transactionFailure_swallowsCountsAndLogsSafely() {
        // GIVEN
        AuditRecord record = record();
        when(transactionManager.getTransaction(any())).thenReturn(status);
        doThrow(new TransactionSystemException(SECRET)).when(transactionManager).commit(status);
        stubCounter(record);
        Logger logger = (Logger) LoggerFactory.getLogger(FacadeAuditWriter.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // WHEN
            assertDoesNotThrow(() -> writer.write(record));
            // THEN
            verify(recorder).record(record);
            verify(failureCounter).increment();
            assertEquals(1, logs.list.size());
            assertEquals("Audit write failed: event_type=LLM_MODEL_CREATED entity_key=openai/evaluator@v1",
                    logs.list.getFirst().getFormattedMessage());
            assertFalse(logs.list.getFirst().getFormattedMessage().contains(SECRET));
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }
    }

    /** Verifies unexpected serialization or runtime failures never turn T07 success into 500. */
    @Test
    @DisplayName("Unexpected runtime failures swallow after rollback and count the failure")
    void write_unexpectedRuntimeFailure_swallowsCountsAndLogsSafely() {
        // GIVEN
        AuditRecord record = record();
        when(transactionManager.getTransaction(any())).thenReturn(status);
        doThrow(new IllegalStateException(SECRET)).when(recorder).record(record);
        stubCounter(record);
        // WHEN
        assertDoesNotThrow(() -> writer.write(record));
        // THEN
        verify(transactionManager).rollback(status);
        verify(failureCounter).increment();
    }

    /** Verifies null input fails before allocating a transaction. */
    @Test
    @DisplayName("A null audit record fails fast without opening a transaction")
    void write_nullRecord_throwsNullPointerException() {
        // GIVEN / WHEN
        NullPointerException actual = assertThrows(NullPointerException.class, () -> writer.write(null));
        // THEN
        assertEquals("The audit record must not be null", actual.getMessage());
        verifyNoInteractions(transactionManager, recorder, meterRegistry);
    }

    /** Configures the exact low-cardinality counter lookup.
     * @param record failed audit write
     */
    private void stubCounter(AuditRecord record) {
        when(meterRegistry.counter(FAILURE_COUNTER, "event_type", record.getEventType())).thenReturn(failureCounter);
    }

    /** Supplies a record with sensitive data outside the permitted log fields.
     * @return action with intentionally private diagnostic sentinels
     */
    private AuditRecord record() {
        return AuditRecord.builder().eventType(AuditActions.LLM_MODEL_CREATED)
                .entityType(AuditEntityTypes.LLM_MODEL).entityKey("openai/evaluator@v1")
                .actorId(SECRET).actorName(SECRET).entityLabel(SECRET).reason(SECRET)
                .correlationId(SECRET).oldValue(Map.of("private", SECRET))
                .newValue(Map.of("private", SECRET)).build();
    }
}
