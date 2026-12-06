package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Tests the transactional audit write boundary in isolation. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Audit recorder")
class AuditRecorderImplTest {

    /** Organization of the audited action. */
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();

    /** Persistence boundary. */
    @Mock
    private AuditEntryRepository repository;

    /** Shared snapshot policy. */
    @Mock
    private AuditSnapshotSanitizer sanitizer;

    /** Trusted request correlation. */
    @Mock
    private AuditCorrelationResolver correlationResolver;

    /** Pre-resolved request identity. */
    @Mock
    private AuditActorContext actorContext;

    /** Unit under test, with all collaborators mocked. */
    @InjectMocks
    private AuditRecorderImpl recorder;

    /** Simulates an active caller transaction. */
    @BeforeEach
    void activateTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
    }

    /** Clears transaction state between tests. */
    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clear();
    }

    /** Supplies a valid audit write builder.
     * @return a complete mandatory write request builder
     */
    private static AuditRecord.AuditRecordBuilder validRecord() {
        return AuditRecord.builder().organizationId(ORGANIZATION_ID)
                .eventType("PARAMETER_CHANGED").entityType("PARAMETER")
                .entityKey("PAR-01").actorKind(AuditActorKind.PERSON);
    }

    /** Supplies invalid required-field combinations.
     * @return invalid audit writes
     */
    static Stream<AuditRecord> invalidRecords() {
        return Stream.of(validRecord().organizationId(null).build(),
                validRecord().actorKind(null).build(),
                validRecord().eventType(null).build(), validRecord().eventType("").build(),
                validRecord().eventType(" ").build(), validRecord().entityType(null).build(),
                validRecord().entityType("").build(), validRecord().entityType(" ").build(),
                validRecord().entityKey(null).build(), validRecord().entityKey("").build(),
                validRecord().entityKey(" ").build());
    }

    /** Captures the persistence call.
     * @return the entity sent to persistence
     */
    private AuditEntry capturedEntry() {
        ArgumentCaptor<AuditEntry> captor = ArgumentCaptor.forClass(AuditEntry.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    /** Verifies explicit names win over request state. */
    @Test
    @DisplayName("An explicit actor name wins without consulting request state")
    void record_explicitName_ignoresContext() {
        // GIVEN
        AuditRecord record = validRecord().actorId("actor-1").actorName("Explicit").build();
        // WHEN
        recorder.record(record);
        // THEN
        assertEquals("Explicit", capturedEntry().getActorName());
        verifyNoInteractions(actorContext);
    }

    /** Verifies matching names and their storage boundary.
     * @param length name length
     */
    @ParameterizedTest
    @ValueSource(ints = {199, 200, 201})
    @DisplayName("A matching request actor supplies a bounded historical name")
    void record_matchingActor_usesContextName(int length) {
        // GIVEN
        when(actorContext.getActorId()).thenReturn("actor-1");
        when(actorContext.getActorName()).thenReturn("x".repeat(length));
        AuditRecord record = validRecord().actorId("actor-1").build();
        // WHEN
        recorder.record(record);
        // THEN
        assertEquals("x".repeat(Math.min(length, 200)), capturedEntry().getActorName());
    }

    /** Verifies mismatched identity never attributes another person's name. */
    @Test
    @DisplayName("A different request actor cannot supply the historical name")
    void record_differentActor_ignoresContextName() {
        // GIVEN
        when(actorContext.getActorId()).thenReturn("other-actor");
        AuditRecord record = validRecord().actorId("actor-1").build();
        // WHEN
        recorder.record(record);
        // THEN
        assertNull(capturedEntry().getActorName());
    }

    /** Verifies record nullRecord rejectsInput. */
    @Test
    @DisplayName("A null record is rejected before any collaborator is used")
    void record_nullRecord_rejectsInput() {
        // GIVEN / WHEN
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> recorder.record(null));
        // THEN
        assertEquals("The audit record must not be null", error.getMessage());
        verifyNoInteractions(repository, sanitizer, correlationResolver);
    }

    /** Verifies record missingRequiredField rejectsInput.
     * @param record scenario input
     */
    @ParameterizedTest
    @MethodSource("invalidRecords")
    @DisplayName("Every missing required field is rejected")
    void record_missingRequiredField_rejectsInput(AuditRecord record) {
        // GIVEN / WHEN
        assertThrows(IllegalArgumentException.class, () -> recorder.record(record));
        // THEN
        verifyNoInteractions(repository, sanitizer, correlationResolver);
    }

    /** Verifies record invalidTypeFormat rejectsInput.
     * @param value scenario input
     */
    @ParameterizedTest
    @ValueSource(strings = {"lower_case", "CamelCase", "1_MODEL", "_MODEL", "MODEL_", "MODEL__NAME", "MODEL NAME", "A-B"})
    @DisplayName("Event and entity types must both use SCREAMING_SNAKE_CASE")
    void record_invalidTypeFormat_rejectsInput(String value) {
        // GIVEN
        AuditRecord invalidEvent = validRecord().eventType(value).build();
        AuditRecord invalidEntity = validRecord().entityType(value).build();
        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> recorder.record(invalidEvent));
        assertThrows(IllegalArgumentException.class, () -> recorder.record(invalidEntity));
        verifyNoInteractions(repository, sanitizer, correlationResolver);
    }

    /** Verifies record withoutTransaction throwsIllegalStateException. */
    @Test
    @DisplayName("No transaction is rejected even on a direct invocation")
    void record_withoutTransaction_throwsIllegalStateException() {
        // GIVEN
        TransactionSynchronizationManager.setActualTransactionActive(false);
        AuditRecord record = validRecord().build();
        // WHEN
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> recorder.record(record));
        // THEN
        assertEquals("The audit entry requires an active transaction", error.getMessage());
        verifyNoInteractions(repository, sanitizer, correlationResolver);
    }

    /** Verifies record readOnlyTransaction throwsIllegalStateException. */
    @Test
    @DisplayName("Read-only transactions cannot silently lose an audit entry")
    void record_readOnlyTransaction_throwsIllegalStateException() {
        // GIVEN
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        AuditRecord record = validRecord().build();
        // WHEN
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> recorder.record(record));
        // THEN
        assertEquals("The audit entry cannot be written inside a read-only transaction", error.getMessage());
        verifyNoInteractions(repository, sanitizer, correlationResolver);
    }

    /** Verifies record missingOptionalFields appliesDefaults.
     * @param blank scenario input
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    @DisplayName("Missing labels and sources default while the instant uses UTC")
    void record_missingOptionalFields_appliesDefaults(String blank) {
        // GIVEN
        AuditRecord record = validRecord().entityLabel(blank).source(blank).build();
        when(correlationResolver.current()).thenReturn("req-9");
        Instant before = Instant.now();
        // WHEN
        recorder.record(record);
        // THEN
        AuditEntry entry = capturedEntry();
        assertEquals(ORGANIZATION_ID, entry.getOrganizationId());
        assertEquals("PARAMETER_CHANGED", entry.getEventType());
        assertEquals("PARAMETER", entry.getEntityType());
        assertEquals("PAR-01", entry.getEntityKey());
        assertEquals("PAR-01", entry.getEntityLabel());
        assertEquals("PERSON", entry.getActorKind());
        assertEquals("backoffice-service", entry.getSource());
        assertEquals("req-9", entry.getCorrelationId());
        assertFalse(entry.getOccurredAt().isBefore(before));
        assertFalse(entry.getOccurredAt().isAfter(Instant.now()));
        assertNull(entry.getActorName());
        assertNull(entry.getId());
        verify(sanitizer).sanitize(null, "oldValue", "PAR-01");
        verify(sanitizer).sanitize(null, "newValue", "PAR-01");
    }

    /** Verifies record completeRecord mapsEveryFieldAndSanitizes. */
    @Test
    @DisplayName("Explicit values are preserved and both snapshots use the shared policy")
    void record_completeRecord_mapsEveryFieldAndSanitizes() {
        // GIVEN
        Instant occurredAt = Instant.parse("2026-01-01T00:00:00Z");
        UUID courseId = UUID.randomUUID();
        Map<String, Object> oldValue = Map.of("api_key", "hidden");
        Map<String, Object> newValue = Map.of("token", "hidden");
        Map<String, Object> safeOld = Map.of("api_key", "****");
        Map<String, Object> safeNew = Map.of("token", "****");
        when(sanitizer.sanitize(oldValue, "oldValue", "PAR-01")).thenReturn(safeOld);
        when(sanitizer.sanitize(newValue, "newValue", "PAR-01")).thenReturn(safeNew);
        AuditRecord record = validRecord().occurredAt(occurredAt).entityLabel("Limit")
                .actorId("actor-1").actorName("Administrator").actorRole("ADMIN")
                .oldValue(oldValue).newValue(newValue).reason("Policy update").courseId(courseId)
                .correlationId("explicit-id").source("courses").sourceEventId("event-1").build();
        // WHEN
        recorder.record(record);
        // THEN
        AuditEntry entry = capturedEntry();
        assertEquals(occurredAt, entry.getOccurredAt());
        assertEquals("Limit", entry.getEntityLabel());
        assertEquals("actor-1", entry.getActorId());
        assertEquals("Administrator", entry.getActorName());
        assertEquals("ADMIN", entry.getActorRole());
        assertEquals(safeOld, entry.getOldValue());
        assertEquals(safeNew, entry.getNewValue());
        assertEquals("Policy update", entry.getReason());
        assertEquals(courseId, entry.getCourseId());
        assertEquals("explicit-id", entry.getCorrelationId());
        assertEquals("courses", entry.getSource());
        assertEquals("event-1", entry.getSourceEventId());
        verifyNoInteractions(correlationResolver);
    }

    /** Verifies record displayNameBoundary limitsBothNames.
     * @param length scenario input
     */
    @ParameterizedTest
    @ValueSource(ints = {199, 200, 201})
    @DisplayName("Display names are truncated only beyond the 200 character boundary")
    void record_displayNameBoundary_limitsBothNames(int length) {
        // GIVEN
        String name = "x".repeat(length);
        AuditRecord record = validRecord().entityLabel(name).actorName(name).build();
        // WHEN
        recorder.record(record);
        // THEN
        AuditEntry entry = capturedEntry();
        assertEquals("x".repeat(Math.min(length, 200)), entry.getEntityLabel());
        assertEquals("x".repeat(Math.min(length, 200)), entry.getActorName());
        assertNull(entry.getCorrelationId());
    }

    /** Verifies record validTypeFormat persists.
     * @param value scenario input
     */
    @ParameterizedTest
    @ValueSource(strings = {"A", "A_1", "LLM2_MODEL"})
    @DisplayName("SCREAMING_SNAKE_CASE accepts single words and numeric suffixes")
    void record_validTypeFormat_persists(String value) {
        // GIVEN
        AuditRecord record = validRecord().eventType(value).entityType(value).build();
        // WHEN
        recorder.record(record);
        // THEN
        assertEquals(value, capturedEntry().getEventType());
    }

    /** Verifies record nonPlainSnapshot propagatesRejection. */
    @Test
    @DisplayName("A rejected snapshot prevents persistence")
    void record_nonPlainSnapshot_propagatesRejection() {
        // GIVEN
        Object value = new Object();
        when(sanitizer.sanitize(value, "oldValue", "PAR-01"))
                .thenThrow(new IllegalArgumentException("Invalid snapshot"));
        AuditRecord record = validRecord().oldValue(value).build();
        // WHEN
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> recorder.record(record));
        // THEN
        assertEquals("Invalid snapshot", error.getMessage());
        verifyNoInteractions(repository);
    }

    /** Supplies oversized identifier and type fields violating database column bounds.
     * @return oversized audit write attempts
     */
    static Stream<AuditRecord> oversizedRecords() {
        return Stream.of(
                validRecord().eventType("A_" + "B".repeat(63)).build(),
                validRecord().entityType("A_" + "B".repeat(63)).build(),
                validRecord().entityKey("k".repeat(101)).build(),
                validRecord().actorId("a".repeat(101)).build(),
                validRecord().actorRole("R".repeat(21)).build(),
                validRecord().source("s".repeat(51)).build(),
                validRecord().sourceEventId("e".repeat(101)).build());
    }

    /** Rejects fields exceeding fixed identifier/type column bounds before writing.
     * @param record invalid oversized audit record
     */
    @ParameterizedTest
    @MethodSource("oversizedRecords")
    @DisplayName("Fields exceeding database identifier or type limits fail before saving")
    void record_oversizedFixedColumn_rejectsInput(AuditRecord record) {
        // GIVEN / WHEN
        assertThrows(IllegalArgumentException.class, () -> recorder.record(record));
        // THEN
        verifyNoInteractions(repository);
    }

    /** Strips NUL bytes, truncates long correlation IDs and clears blank reasons cleanly. */
    @Test
    @DisplayName("NUL characters are cleaned, correlationId is capped at 100 chars and blank reason becomes null")
    void record_nulCorrelationAndBlankReason_normalizesFields() {
        // GIVEN
        AuditRecord record = validRecord()
                .entityKey("PAR\u0000-01")
                .entityLabel("Lab\u0000el")
                .actorId("actor\u0000-1")
                .actorName("Nom\u0000bre")
                .reason("   ")
                .correlationId("c".repeat(120))
                .build();
        // WHEN
        recorder.record(record);
        // THEN
        AuditEntry saved = capturedEntry();
        assertEquals("PAR-01", saved.getEntityKey());
        assertEquals("Label", saved.getEntityLabel());
        assertEquals("actor-1", saved.getActorId());
        assertEquals("Nombre", saved.getActorName());
        assertEquals("c".repeat(100), saved.getCorrelationId());
        assertNull(saved.getReason());
    }

    /** Delegates source-event existence checks without exposing the repository. */
    @Test
    @DisplayName("existsBySourceAndSourceEventId delegates cleanly to repository")
    void existsBySourceAndSourceEventId_delegatesToRepository() {
        // GIVEN
        when(repository.existsBySourceAndSourceEventId("course-service", "evt-1")).thenReturn(true);
        when(repository.existsBySourceAndSourceEventId("course-service", "evt-2")).thenReturn(false);
        // WHEN / THEN
        assertTrue(recorder.existsBySourceAndSourceEventId("course-service", "evt-1"));
        assertFalse(recorder.existsBySourceAndSourceEventId("course-service", "evt-2"));
    }
}
