package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSourceLookup;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSources;
import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNames;
import ar.edu.utn.frc.tup.p4.reporting.configs.CourseAuditProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEvent.CourseAuditEventBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.mock.env.MockEnvironment;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies course audit projection without persistence or remote lookups. */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("Course audit projector")
class CourseAuditProjectorTest {

    /** Trusted organization resolved by the consumer. */
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();
    /** Trusted identity deliberately different from the parsed identity. */
    private static final String EVENT_ID = UUID.randomUUID().toString();
    /** Cohort used by both the audit association and name lookup. */
    private static final UUID COHORT_ID = UUID.randomUUID();
    /** Source event time retained without reinterpretation. */
    private static final Instant OCCURRED_AT = Instant.parse("2026-11-12T10:00:00Z");
    /** Historic short cohort identifier. */
    private static final String ENTITY_KEY = "COH-ABCDEF12";
    /** Logical audit consumer, independent from lifecycle counters. */
    private static final String CONSUMER = "courses-audit-consumer";
    /** Course source topic. */
    private static final String TOPIC = "courses.events";
    /** Event author. */
    private static final String ACTOR_ID = UUID.randomUUID().toString();
    /** Affected professor, not necessarily the author. */
    private static final String PROFESSOR_ID = UUID.randomUUID().toString();
    /** Transactional processed-event registry. */
    @Mock
    private ProcessedEventRegistry registry;
    /** Durable replay backstop. */
    @Mock
    private AuditSourceLookup sourceLookup;
    /** Audit persistence boundary. */
    @Mock
    private AuditRecorder recorder;
    /** Projection kill switch. */
    @Mock
    private CourseAuditProperties properties;
    /** Unit with every dependency mocked. */
    @InjectMocks
    private CourseAuditProjector projector;

    /** Verifies each supported action and the complete common row contract.
     * @param event parsed facts with immutable snapshots
     */
    @ParameterizedTest
    @MethodSource("events")
    @DisplayName("Maps all five course governance actions and enriches copies")
    void project_supportedAction_recordsExpectedFields(CourseAuditEvent event) {
        // GIVEN
        CourseAuditNames names = accept(event, CourseAuditNames.builder().courseName("Java")
                .actorName("An Author").professorName("A Professor").build());
        // WHEN
        CourseAuditProjectionOutcome outcome = projector.project(event, EVENT_ID, ORGANIZATION_ID, names);
        // THEN
        assertThat(outcome).isEqualTo(CourseAuditProjectionOutcome.RECORDED);
        AuditRecord record = recorded();
        assertThat(record.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
        assertThat(record.getOccurredAt()).isEqualTo(OCCURRED_AT);
        assertThat(record.getEventType()).isEqualTo(event.getEventType());
        assertThat(record.getEntityType()).isEqualTo(AuditEntityTypes.COURSE_COHORT);
        assertThat(record.getEntityKey()).isEqualTo(ENTITY_KEY);
        assertThat(record.getEntityLabel()).isEqualTo("Java");
        assertThat(record.getCourseId()).isEqualTo(COHORT_ID);
        assertThat(record.getActorId()).isEqualTo(ACTOR_ID);
        assertThat(record.getActorName()).isEqualTo("An Author");
        assertThat(record.getActorKind()).isEqualTo(AuditActorKind.PERSON);
        assertThat(record.getActorRole()).isNull();
        assertThat(record.getReason()).isNull();
        assertThat(record.getCorrelationId()).isEqualTo("request-1");
        assertThat(record.getSource()).isEqualTo(AuditSources.COURSE_SERVICE);
        assertThat(record.getSourceEventId()).isEqualTo(EVENT_ID);
        assertThat(record.getOldValue()).isEqualTo(enriched(event.getOldValue(), event));
        assertThat(record.getNewValue()).isEqualTo(enriched(event.getNewValue(), event));
        if (event.getOldValue() != null) {
            assertThat(event.getOldValue()).doesNotContainKey("professor_name");
        }
        if (event.getNewValue() != null) {
            assertThat(event.getNewValue()).doesNotContainKey("professor_name");
        }
        InOrder order = inOrder(registry, sourceLookup);
        order.verify(registry).shouldProcess(ORGANIZATION_ID, EVENT_ID, event.getEventType(), TOPIC, CONSUMER);
        order.verify(sourceLookup).existsBySourceAndSourceEventId(AuditSources.COURSE_SERVICE, EVENT_ID);
    }

    /** Unknown authors remain system actions even if a name is supplied.
     * @param type supported system action
     */
    @ParameterizedTest
    @ValueSource(strings = {AuditActions.COURSE_COHORT_ACTIVATED,
            AuditActions.COURSE_COHORT_ARCHIVED, AuditActions.COURSE_COHORT_AI_TOGGLED})
    @DisplayName("Actions without an author remain SYSTEM with no actor name")
    void project_nullActor_recordsSystem(String type) {
        // GIVEN
        CourseAuditEvent event = event(type).actorId(null).build();
        CourseAuditNames names = accept(event, CourseAuditNames.builder().actorName("Must not be attributed").build());
        // WHEN
        projector.project(event, EVENT_ID, ORGANIZATION_ID, names);
        // THEN
        AuditRecord record = recorded();
        assertThat(record.getActorKind()).isEqualTo(AuditActorKind.SYSTEM);
        assertThat(record.getActorId()).isNull();
        assertThat(record.getActorName()).isNull();
    }

    /** Null or blank course names use the stable cohort key.
     * @param name unavailable course name
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    @DisplayName("Unavailable names do not prevent recording")
    void project_unavailableNames_usesKeyAndNullNames(String name) {
        // GIVEN
        CourseAuditEvent event = event(AuditActions.PROFESSOR_ASSIGNED).professorId(PROFESSOR_ID)
                .newValue(Map.of("professor_id", PROFESSOR_ID, "role", "PROFESSOR")).build();
        CourseAuditNames names = accept(event, CourseAuditNames.builder().courseName(name).build());
        // WHEN
        projector.project(event, EVENT_ID, ORGANIZATION_ID, names);
        // THEN
        AuditRecord record = recorded();
        assertThat(record.getEntityLabel()).isEqualTo(ENTITY_KEY);
        assertThat(record.getActorName()).isNull();
        Map<String, Object> expected = new LinkedHashMap<>(event.getNewValue());
        expected.put("professor_name", null);
        assertThat(record.getNewValue()).isEqualTo(expected);
    }

    /** Missing event time uses the projection clock. */
    @Test
    @DisplayName("Missing reported time falls back to the current instant")
    void project_noTimeOrCorrelation_usesNowAndNullCorrelation() {
        // GIVEN
        CourseAuditEvent event = event(AuditActions.COURSE_COHORT_ARCHIVED)
                .occurredAt(null).correlationId(null).build();
        CourseAuditNames names = accept(event, CourseAuditNames.builder().build());
        Instant before = Instant.now();
        // WHEN
        projector.project(event, EVENT_ID, ORGANIZATION_ID, names);
        // THEN
        AuditRecord record = recorded();
        assertThat(record.getOccurredAt()).isBetween(before, Instant.now());
        assertThat(record.getCorrelationId()).isNull();
    }

    /** Registry duplicates never reach persistence. */
    @Test
    @DisplayName("Processed-event duplicates skip all remaining boundaries")
    void project_processedDuplicate_skipsRecorder() {
        // GIVEN
        when(properties.isEnabled()).thenReturn(true);
        CourseAuditEvent event = event(AuditActions.COURSE_COHORT_ARCHIVED).build();
        CourseAuditNames names = null;
        // WHEN
        CourseAuditProjectionOutcome outcome = projector.project(event, EVENT_ID, ORGANIZATION_ID, names);
        // THEN
        assertThat(outcome).isEqualTo(CourseAuditProjectionOutcome.DUPLICATE);
        verify(registry).shouldProcess(ORGANIZATION_ID, EVENT_ID, event.getEventType(), TOPIC, CONSUMER);
        verifyNoInteractions(sourceLookup, recorder);
    }

    /** Lost processed-event history does not duplicate the audit row. */
    @Test
    @DisplayName("Existing audit source identity skips the recorder")
    void project_existingAuditEntry_skipsRecorder() {
        // GIVEN
        when(properties.isEnabled()).thenReturn(true);
        CourseAuditEvent event = event(AuditActions.COURSE_COHORT_ARCHIVED).build();
        when(registry.shouldProcess(ORGANIZATION_ID, EVENT_ID, event.getEventType(), TOPIC, CONSUMER)).thenReturn(true);
        when(sourceLookup.existsBySourceAndSourceEventId(AuditSources.COURSE_SERVICE, EVENT_ID)).thenReturn(true);
        CourseAuditNames names = null;
        // WHEN
        CourseAuditProjectionOutcome outcome = projector.project(event, EVENT_ID, ORGANIZATION_ID, names);
        // THEN
        assertThat(outcome).isEqualTo(CourseAuditProjectionOutcome.DUPLICATE);
        verifyNoInteractions(recorder);
    }

    /** Disabled projection has no side effects or input access. */
    @Test
    @DisplayName("The disabled switch bypasses every projection dependency")
    void project_disabled_touchesNothing() {
        // GIVEN
        when(properties.isEnabled()).thenReturn(false);
        // WHEN
        CourseAuditProjectionOutcome outcome = projector.project(null, null, null, null);
        // THEN
        assertThat(outcome).isEqualTo(CourseAuditProjectionOutcome.DISABLED);
        verifyNoInteractions(registry, sourceLookup, recorder);
    }

    /** Recorder failures must trigger the listener's rollback and retries. */
    @Test
    @DisplayName("Recorder exceptions propagate unchanged to the caller")
    void project_recorderFails_propagatesException() {
        // GIVEN
        CourseAuditEvent event = event(AuditActions.COURSE_COHORT_ARCHIVED).build();
        CourseAuditNames names = accept(event, CourseAuditNames.builder().build());
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(recorder).record(any(AuditRecord.class));
        // WHEN
        IllegalStateException actual = assertThrows(IllegalStateException.class,
                () -> projector.project(event, EVENT_ID, ORGANIZATION_ID, names));
        // THEN
        assertSame(failure, actual);
    }

    /** Null resolved names (such as a missed pre-check) still persist safely. */
    @Test
    @DisplayName("Null resolved names strip NULs and fall back to entity key")
    void project_nullNamesAndNulCorrelation_persistsSafely() {
        // GIVEN
        CourseAuditEvent event = event(AuditActions.PROFESSOR_ASSIGNED).professorId(PROFESSOR_ID)
                .correlationId("corr\u0000-" + "x".repeat(120))
                .newValue(Map.of("professor_id", PROFESSOR_ID, "role", "PROFESSOR")).build();
        accept(event, null);
        // WHEN
        CourseAuditProjectionOutcome outcome = projector.project(event, EVENT_ID, ORGANIZATION_ID, null);
        // THEN
        assertThat(outcome).isEqualTo(CourseAuditProjectionOutcome.RECORDED);
        AuditRecord record = recorded();
        assertThat(record.getEntityLabel()).isEqualTo(ENTITY_KEY);
        assertThat(record.getActorName()).isNull();
        assertThat(record.getCorrelationId()).isEqualTo(("corr-" + "x".repeat(120)).substring(0, 100));
    }

    /** Read-only duplicate probe skips external lookups on already projected events. */
    @Test
    @DisplayName("alreadyProjected detects disabled switch, registry and repository hits")
    void alreadyProjected_checksSwitchAndStores() {
        // GIVEN
        when(properties.isEnabled()).thenReturn(false);
        assertThat(projector.alreadyProjected(ORGANIZATION_ID, EVENT_ID)).isTrue();
        when(properties.isEnabled()).thenReturn(true);
        assertThat(projector.alreadyProjected(null, EVENT_ID)).isFalse();
        assertThat(projector.alreadyProjected(ORGANIZATION_ID, " ")).isFalse();
        when(registry.isProcessed(ORGANIZATION_ID, EVENT_ID, CONSUMER)).thenReturn(true);
        // WHEN / THEN registry hit
        assertThat(projector.alreadyProjected(ORGANIZATION_ID, EVENT_ID)).isTrue();
        // GIVEN source lookup hit
        when(registry.isProcessed(ORGANIZATION_ID, EVENT_ID, CONSUMER)).thenReturn(false);
        when(sourceLookup.existsBySourceAndSourceEventId(AuditSources.COURSE_SERVICE, EVENT_ID)).thenReturn(true);
        // WHEN / THEN source lookup hit and miss
        assertThat(projector.alreadyProjected(ORGANIZATION_ID, EVENT_ID)).isTrue();
        when(sourceLookup.existsBySourceAndSourceEventId(AuditSources.COURSE_SERVICE, EVENT_ID)).thenReturn(false);
        assertThat(projector.alreadyProjected(ORGANIZATION_ID, EVENT_ID)).isFalse();
    }

    /** Configuration defaults on, and the documented key binds off. */
    @Test
    @DisplayName("Course audit is enabled by default and can be disabled by binding")
    void properties_disabledKey_bindsFalse() {
        // GIVEN
        CourseAuditProperties defaults = new CourseAuditProperties();
        MockEnvironment environment = new MockEnvironment().withProperty("audit.course-events.enabled", "false");
        // WHEN
        CourseAuditProperties bound = Binder.get(environment)
                .bind("audit.course-events", Bindable.of(CourseAuditProperties.class)).get();
        // THEN
        assertThat(defaults.isEnabled()).isTrue();
        assertThat(bound.isEnabled()).isFalse();
    }

    /** Stubs the accepted event path only.
     * @param event parsed event
     * @param names historic names
     * @return pre-resolved names passed to projection
     */
    private CourseAuditNames accept(CourseAuditEvent event, CourseAuditNames names) {
        when(properties.isEnabled()).thenReturn(true);
        when(registry.shouldProcess(ORGANIZATION_ID, EVENT_ID, event.getEventType(), TOPIC, CONSUMER)).thenReturn(true);
        return names;
    }

    /** Captures the write contract.
     * @return recorded action
     */
    private AuditRecord recorded() {
        ArgumentCaptor<AuditRecord> captor = ArgumentCaptor.forClass(AuditRecord.class);
        verify(recorder).record(captor.capture());
        return captor.getValue();
    }

    /** Supplies common facts while leaving action-specific maps explicit.
     * @param type governance action
     * @return builder for one parsed event
     */
    private static CourseAuditEventBuilder event(String type) {
        return CourseAuditEvent.builder().eventId(UUID.randomUUID()).organizationId(UUID.randomUUID())
                .eventType(type).occurredAt(OCCURRED_AT).cohortId(COHORT_ID).courseBaseId(UUID.randomUUID())
                .actorId(ACTOR_ID).entityKey(ENTITY_KEY).correlationId("request-1");
    }

    /** Supplies all five parsed action shapes.
     * @return supported governance facts
     */
    private static Stream<CourseAuditEvent> events() {
        return Stream.of(
                event(AuditActions.COURSE_COHORT_ACTIVATED)
                        .newValue(Map.of("status", "ACTIVE", "start_date", "2026-01-01", "end_date", "2026-12-31")).build(),
                event(AuditActions.COURSE_COHORT_ARCHIVED).newValue(Map.of("status", "ARCHIVED")).build(),
                event(AuditActions.PROFESSOR_ASSIGNED).professorId(PROFESSOR_ID).professorRole("PROFESSOR")
                        .newValue(Map.of("professor_id", PROFESSOR_ID, "role", "PROFESSOR")).build(),
                event(AuditActions.PROFESSOR_UNASSIGNED).professorId(PROFESSOR_ID)
                        .oldValue(Map.of("professor_id", PROFESSOR_ID)).build(),
                event(AuditActions.COURSE_COHORT_AI_TOGGLED).aiEnabled(false).newValue(Map.of("ai_enabled", false)).build());
    }

    /** Builds expected enrichment without changing parser input.
     * @param values original snapshot
     * @param event parsed action
     * @return original or enriched snapshot
     */
    private static Map<String, Object> enriched(Map<String, Object> values, CourseAuditEvent event) {
        if (values == null || event.getProfessorId() == null) {
            return values;
        }
        Map<String, Object> expected = new LinkedHashMap<>(values);
        expected.put("professor_name", "A Professor");
        return expected;
    }
}
