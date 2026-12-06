package ar.edu.utn.frc.tup.p4.services.kafka;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CohortInvitationsRequested;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortActivated;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortAiToggled;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortArchived;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortCalibrationDue;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.InvitationEntry;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorUnassigned;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentEnrolled;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentGroupChanged;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentUnenrolled;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.SurveySummaryClosed;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.EmailCohortInvitationAlert;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.EnrollmentRequestPending;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Covers the wire format the platform contract demands (contratos-kafka v8):
 * the exact snake_case keys of every published event and ISO-8601 dates.
 */
@ExtendWith(MockitoExtension.class)
class KafkaEventPublisherTest {

    /** Instant with a known ISO-8601 representation. */
    private static final Instant WHEN = Instant.parse("2026-09-28T03:30:00Z");

    /** The six fields of the canonical envelope, in snake_case. */
    private static final Set<String> ENVELOPE_KEYS =
            Set.of("event_id", "event_type", "event_version", "timestamp", "producer", "payload", "organization_id");

    /** A key with an upper-case letter after a lower-case one is camelCase. */
    private static final Pattern CAMEL_CASE = Pattern.compile(".*[a-z][A-Z].*");

    private static final UUID COHORT_ID = UUID.fromString("786b5411-3abe-42a7-a49d-f42f64d6d001");

    private static final UUID BASE_ID = UUID.fromString("3207945e-0256-48ce-bf44-07b84d722d8a");

    private static final UUID ENROLLMENT_ID = UUID.fromString("a1b2c3d4-e5f6-7890-abcd-ef1234567890");

    private static final UUID STUDENT_ID = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");

    private static final UUID USER_ID = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Mock
    private JdbcTemplate database;

    private KafkaEventPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new KafkaEventPublisher(
                kafkaTemplate, new KafkaIntegrationProperties(), new KafkaEventWire(), database);
        org.mockito.Mockito.lenient()
                .when(database.queryForObject(any(String.class), eq(UUID.class), any(UUID.class)))
                .thenReturn(TestOrganization.ID);
    }

    private EventEnvelope<Map<String, Object>> event() {
        return new EventEnvelope<>(
                UUID.randomUUID(), "TEST_EVENT", 1, WHEN, "tpi-course", TestOrganization.ID,
                Map.of("course_cohort_id", COHORT_ID));
    }

    private <T> EventEnvelope<T> event(String eventType, T payload) {
        return new EventEnvelope<>(
                UUID.randomUUID(), eventType, 1, WHEN, CourseEventTypes.EVENT_PRODUCER, TestOrganization.ID, payload);
    }

    private <T> EventEnvelope<T> unscopedEvent(String eventType, T payload) {
        return new EventEnvelope<>(
                UUID.randomUUID(), eventType, 1, WHEN, CourseEventTypes.EVENT_PRODUCER, payload);
    }

    /** Publishes on courses.events and returns the JSON that reached the broker. */
    @SuppressWarnings("unchecked")
    private JsonNode publishedOnCourses(EventEnvelope<?> envelope) throws Exception {
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(new CompletableFuture<>());
        publisher.publish("key", envelope);
        return sentBody("courses.events");
    }

    /** Publishes on notifications.events and returns the JSON that reached the broker. */
    @SuppressWarnings("unchecked")
    private JsonNode publishedOnNotifications(EventEnvelope<?> envelope) throws Exception {
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(new CompletableFuture<>());
        publisher.publishTo("notifications.events", "key", envelope);
        return sentBody("notifications.events");
    }

    @SuppressWarnings("unchecked")
    private JsonNode sentBody(String topic) throws Exception {
        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, String> record = recordCaptor.getValue();
        assertEquals(topic, record.topic());
        return new ObjectMapper().readTree(record.value());
    }

    private static Set<String> keys(JsonNode node) {
        Set<String> keys = new HashSet<>();
        node.fieldNames().forEachRemaining(keys::add);
        return keys;
    }

    /** Every key of the tree that is camelCase, skipping the template variables of a mail. */
    private static List<String> camelCaseKeys(JsonNode node) {
        List<String> found = new ArrayList<>();
        if (node.isObject()) {
            node.fields().forEachRemaining(field -> {
                if (CAMEL_CASE.matcher(field.getKey()).matches()) {
                    found.add(field.getKey());
                }
                if (!"variables".equals(field.getKey())) {
                    found.addAll(camelCaseKeys(field.getValue()));
                }
            });
        } else if (node.isArray()) {
            node.forEach(element -> found.addAll(camelCaseKeys(element)));
        }
        return found;
    }

    private static void assertWire(JsonNode root, String eventType, Set<String> payloadKeys) {
        assertEquals(ENVELOPE_KEYS, keys(root), "envelope keys");
        assertEquals(eventType, root.path("event_type").asText());
        assertEquals(1, root.path("event_version").asInt());
        assertEquals("2026-09-28T03:30:00Z", root.path("timestamp").asText());
        assertTrue(root.path("timestamp").isTextual(), "the timestamp travels as ISO-8601 text");
        assertEquals(payloadKeys, keys(root.path("payload")), "payload keys");
        assertEquals(List.of(), camelCaseKeys(root), "no camelCase key may travel");
    }

    @Test
    void rejectsAnEventThatHasNoOrganizationToPublishUnder() {
        EventEnvelope<String> orphan = new EventEnvelope<>(
                UUID.randomUUID(), "TEST_EVENT", 1, WHEN, "tpi-course", "payload");

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> publisher.publish("key", orphan));

        org.mockito.Mockito.verifyNoInteractions(kafkaTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesAGlobalEventWithoutOrganization() throws Exception {
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
        EventEnvelope<String> global = new EventEnvelope<>(
                UUID.randomUUID(), "CATALOG_EVENT", 1, WHEN, "tpi-course", "payload");

        publisher.publishGlobalTo("catalog.topic", "key", global);

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        assertFalse(new ObjectMapper().readTree(recordCaptor.getValue().value()).has("organization_id"));
        assertNull(recordCaptor.getValue().headers().lastHeader("organization_id"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesOrganizationInEnvelopeAndHeader() throws Exception {
        UUID organizationId = TestOrganization.ID;
        EventEnvelope<Map<String, Object>> event = new EventEnvelope<>(UUID.randomUUID(), "TEST_EVENT", 1,
                WHEN, "tpi-course", organizationId, Map.of("course_cohort_id", COHORT_ID));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        publisher.publish("key", event);

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, String> record = recordCaptor.getValue();
        assertEquals(organizationId.toString(),
                new ObjectMapper().readTree(record.value()).path("organization_id").asText());
        assertEquals(organizationId.toString(), new String(
                record.headers().lastHeader("organization_id").value(), StandardCharsets.UTF_8));
    }

    @Test
    void rejectsAnEnvelopeWhoseOrganizationDoesNotMatchThePersistedCohort() {
        EventEnvelope<Map<String, Object>> event = new EventEnvelope<>(UUID.randomUUID(), "TEST_EVENT", 1,
                WHEN, "tpi-course", UUID.randomUUID(), Map.of("course_cohort_id", COHORT_ID));

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> publisher.publish("key", event));

        org.mockito.Mockito.verifyNoInteractions(kafkaTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesAsyncCourseEventOrganizationFromThePersistedCohort() throws Exception {
        UUID organizationId = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        JdbcTemplate database = org.mockito.Mockito.mock(JdbcTemplate.class);
        publisher = new KafkaEventPublisher(kafkaTemplate, new KafkaIntegrationProperties(),
                new KafkaEventWire(), database);
        when(database.queryForObject(any(String.class), eq(UUID.class), eq(COHORT_ID)))
                .thenReturn(organizationId);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
        CourseCohortActivated payload = new CourseCohortActivated(COHORT_ID, BASE_ID,
                UUID.randomUUID(), LocalDate.now(), LocalDate.now().plusDays(30));

        publisher.publish("cohort", unscopedEvent(CourseEventTypes.COURSE_COHORT_ACTIVATED, payload));

        assertEquals(organizationId.toString(), sentBody("courses.events").path("organization_id").asText());
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesArchivedEventWithPersistedOrganizationInEnvelopeAndHeader() throws Exception {
        UUID organizationId = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        JdbcTemplate database = org.mockito.Mockito.mock(JdbcTemplate.class);
        publisher = new KafkaEventPublisher(kafkaTemplate, new KafkaIntegrationProperties(),
                new KafkaEventWire(), database);
        when(database.queryForObject(any(String.class), eq(UUID.class), eq(COHORT_ID)))
                .thenReturn(organizationId);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
        CourseCohortArchived payload = new CourseCohortArchived(
                COHORT_ID, BASE_ID, USER_ID, List.of(), WHEN);

        publisher.publish("cohort", unscopedEvent(CourseEventTypes.COURSE_COHORT_ARCHIVED, payload));

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, String> record = recordCaptor.getValue();
        assertEquals(organizationId.toString(),
                new ObjectMapper().readTree(record.value()).path("organization_id").asText());
        assertEquals(organizationId.toString(), new String(
                record.headers().lastHeader("organization_id").value(), StandardCharsets.UTF_8));
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesOrganizationFromNestedMaterialPayload() throws Exception {
        UUID organizationId = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        JdbcTemplate database = org.mockito.Mockito.mock(JdbcTemplate.class);
        publisher = new KafkaEventPublisher(kafkaTemplate, new KafkaIntegrationProperties(),
                new KafkaEventWire(), database);
        when(database.queryForObject(any(String.class), eq(UUID.class), eq(COHORT_ID)))
                .thenReturn(organizationId);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
        Map<String, Object> payload = Map.of(
                "retired", Map.of("course_cohort_id", COHORT_ID.toString()),
                "published", Map.of("material_id", UUID.randomUUID().toString()));

        publisher.publish("cohort", unscopedEvent("COURSE_MATERIAL_REPLACED", payload));

        assertEquals(organizationId.toString(), sentBody("courses.events").path("organization_id").asText());
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesInvitationAlertOrganizationFromItsCorrelationCohort() throws Exception {
        UUID organizationId = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        JdbcTemplate database = org.mockito.Mockito.mock(JdbcTemplate.class);
        publisher = new KafkaEventPublisher(kafkaTemplate, new KafkaIntegrationProperties(),
                new KafkaEventWire(), database);
        when(database.queryForObject(any(String.class), eq(UUID.class), eq(COHORT_ID)))
                .thenReturn(organizationId);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
        EmailCohortInvitationAlert payload = new EmailCohortInvitationAlert(
                "professor@example.test", Map.of(), COHORT_ID.toString());

        publisher.publishTo("notifications.events", "professor",
                unscopedEvent(CourseEventTypes.EMAIL_COHORT_INVITATION_ALERT, payload));

        assertEquals(organizationId.toString(), sentBody("notifications.events").path("organization_id").asText());
    }

    @Test
    void doesNotUseRequestOrganizationWhenThePersistedOwnerCannotBeResolved() {
        JdbcTemplate database = org.mockito.Mockito.mock(JdbcTemplate.class);
        publisher = new KafkaEventPublisher(kafkaTemplate, new KafkaIntegrationProperties(),
                new KafkaEventWire(), database);
        when(database.queryForObject(any(String.class), eq(UUID.class), eq(COHORT_ID)))
                .thenThrow(new org.springframework.dao.EmptyResultDataAccessException(1));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            CourseCohortArchived payload = new CourseCohortArchived(COHORT_ID, BASE_ID, WHEN);

            org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                    () -> publisher.publish("cohort",
                            unscopedEvent(CourseEventTypes.COURSE_COHORT_ARCHIVED, payload)));

            org.mockito.Mockito.verifyNoInteractions(kafkaTemplate);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesTheSurveySummaryOrganizationFromTheCohortNamedCourseId() throws Exception {
        UUID organizationId = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        JdbcTemplate database = org.mockito.Mockito.mock(JdbcTemplate.class);
        publisher = new KafkaEventPublisher(kafkaTemplate, new KafkaIntegrationProperties(),
                new KafkaEventWire(), database);
        when(database.queryForObject(any(String.class), eq(UUID.class), eq(COHORT_ID)))
                .thenReturn(organizationId);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
        SurveySummaryClosed payload = new SurveySummaryClosed(COHORT_ID, 3, 2, null, null);

        publisher.publish("cohort", unscopedEvent(CourseEventTypes.SURVEY_SUMMARY_CLOSED, payload));

        assertEquals(organizationId.toString(), sentBody("courses.events").path("organization_id").asText());
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesToTheCourseTopicWithTheProvidedKey() {
        CompletableFuture<SendResult<String, String>> sendResult = new CompletableFuture<>();
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(sendResult);

        assertSame(sendResult, publisher.publish("cohort-key", event()));

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        assertEquals("courses.events", recordCaptor.getValue().topic());
        assertEquals("cohort-key", recordCaptor.getValue().key());
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesToAnotherServicesTopicWhenAsked() {
        CompletableFuture<SendResult<String, String>> sendResult = new CompletableFuture<>();
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(sendResult);

        assertSame(sendResult,
                publisher.publishTo("notifications.events", "professor-key", event()));

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        assertEquals("notifications.events", recordCaptor.getValue().topic());
        assertEquals("professor-key", recordCaptor.getValue().key());
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesWithRequiredPlatformHeaders() {
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
        EventEnvelope<?> envelope = event();
        publisher.publish("key", envelope);

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, String> record = recordCaptor.getValue();

        assertEquals(envelope.eventId().toString(),
                new String(record.headers().lastHeader("eventId").value(), StandardCharsets.UTF_8));
        assertEquals(envelope.eventType(),
                new String(record.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8));

        String traceparent = new String(record.headers().lastHeader("traceparent").value(), StandardCharsets.UTF_8);
        assertTrue(traceparent.matches("^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$"),
                "traceparent must adhere to W3C Trace Context");

        String requestId = new String(record.headers().lastHeader("X-Request-Id").value(), StandardCharsets.UTF_8);
        assertNotNull(requestId);
        assertFalse(requestId.isBlank());
        assertEquals(TestOrganization.ID.toString(),
                new String(record.headers().lastHeader("organization_id").value(), StandardCharsets.UTF_8));
    }

    @Test
    @SuppressWarnings("unchecked")
    void propagatesHeadersFromIncomingRequestContext() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        request.addHeader("X-Request-Id", "custom-request-id-123");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        try {
            when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
            publisher.publish("key", event());

            ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                    ArgumentCaptor.forClass(ProducerRecord.class);
            verify(kafkaTemplate).send(recordCaptor.capture());
            ProducerRecord<String, String> record = recordCaptor.getValue();

            assertEquals("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                    new String(record.headers().lastHeader("traceparent").value(), StandardCharsets.UTF_8));
            assertEquals("custom-request-id-123",
                    new String(record.headers().lastHeader("X-Request-Id").value(), StandardCharsets.UTF_8));
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void propagatesHeadersFromMdcWhenRequestContextIsEmpty() {
        MDC.put("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        MDC.put("requestId", "mdc-request-id-456");

        try {
            when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
            publisher.publish("key", event());

            ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                    ArgumentCaptor.forClass(ProducerRecord.class);
            verify(kafkaTemplate).send(recordCaptor.capture());
            ProducerRecord<String, String> record = recordCaptor.getValue();

            assertEquals("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                    new String(record.headers().lastHeader("traceparent").value(), StandardCharsets.UTF_8));
            assertEquals("mdc-request-id-456",
                    new String(record.headers().lastHeader("X-Request-Id").value(), StandardCharsets.UTF_8));
        } finally {
            MDC.clear();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void generatesValidTraceparentWhenIncomingTraceparentIsInvalid() {
        List<String> invalidTraceparents = List.of(
                "00-4BF92F3577B34DA6A3CE929D0E0E4736-00F067AA0BA902B7-01", // Uppercase
                "00-00000000000000000000000000000000-00f067aa0ba902b7-01", // All-zero traceId
                "00-4bf92f3577b34da6a3ce929d0e0e4736-0000000000000000-01", // All-zero parentId
                "01-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01", // Wrong version
                "broken-traceparent"
        );

        for (String invalid : invalidTraceparents) {
            org.mockito.Mockito.reset(kafkaTemplate);
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addHeader("traceparent", invalid);
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

            try {
                when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
                publisher.publish("key", event());

                ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                        ArgumentCaptor.forClass(ProducerRecord.class);
                verify(kafkaTemplate).send(recordCaptor.capture());
                ProducerRecord<String, String> record = recordCaptor.getValue();

                String traceparent = new String(record.headers().lastHeader("traceparent").value(), StandardCharsets.UTF_8);
                assertTrue(traceparent.matches("^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$"),
                        "Expected valid generated traceparent for invalid input: " + invalid);
                assertFalse(traceparent.contains("00000000000000000000000000000000"));
                assertFalse(traceparent.contains("-0000000000000000-"));
                assertFalse(traceparent.equals(invalid));
            } finally {
                RequestContextHolder.resetRequestAttributes();
            }
        }
    }

    @Test
    void writesTheTimestampAsIsoAndNotAsAnEpochNumber() throws Exception {
        JsonNode body = publishedOnCourses(event());

        assertEquals("2026-09-28T03:30:00Z", body.path("timestamp").textValue(),
                "the contract requires ISO-8601; JsonSerializer would write an epoch number");
    }

    @Test
    void sendsTheEnvelopeAlreadySerializedInSnakeCase() throws Exception {
        JsonNode body = publishedOnCourses(event());

        assertEquals(ENVELOPE_KEYS, keys(body));
        assertEquals("TEST_EVENT", body.path("event_type").asText());
        assertEquals("tpi-course", body.path("producer").asText());
    }

    // --- courses.events ----------------------------------------------------

    @Test
    void courseCohortActivatedTravelsInSnakeCaseWithIsoDates() throws Exception {
        JsonNode body = publishedOnCourses(event(CourseEventTypes.COURSE_COHORT_ACTIVATED,
                new CourseCohortActivated(COHORT_ID, BASE_ID, UUID.randomUUID(),
                        LocalDate.of(2026, 9, 15), LocalDate.of(2026, 12, 15), USER_ID, List.of(STUDENT_ID))));

        assertWire(body, "COURSE_COHORT_ACTIVATED", Set.of("course_cohort_id", "course_base_id",
                "institution_id", "start_date", "end_date", "actor_id", "user_ids"));
        assertEquals(STUDENT_ID.toString(), body.path("payload").path("user_ids").get(0).textValue());
        assertEquals("2026-09-15", body.path("payload").path("start_date").textValue());
        assertEquals("2026-12-15", body.path("payload").path("end_date").textValue());
        assertEquals(USER_ID.toString(), body.path("payload").path("actor_id").textValue());
    }

    @Test
    void courseCohortCalibrationDueTravelsInSnakeCaseWithIsoDates() throws Exception {
        JsonNode body = publishedOnCourses(event(CourseEventTypes.COURSE_COHORT_CALIBRATION_DUE,
                new CourseCohortCalibrationDue(COHORT_ID, BASE_ID, LocalDate.of(2026, 3, 15), true, Instant.now(), true,
                        "UTC", List.of(UUID.randomUUID()), UUID.randomUUID(),
                        Instant.parse("2026-10-10T12:00:00Z"))));

        assertWire(body, "COURSE_COHORT_CALIBRATION_DUE", Set.of(
                "course_cohort_id", "course_base_id", "start_date", "ai_enabled", "ai_requested_at", "active", "time_zone",
                "titular_professor_ids", "created_by_user_id", "snapshot_at"));
        assertEquals("2026-03-15", body.path("payload").path("start_date").textValue());
        assertEquals("2026-10-10T12:00:00Z", body.path("payload").path("snapshot_at").textValue());
    }

    @Test
    void professorAssignedTravelsInSnakeCase() throws Exception {
        JsonNode body = publishedOnCourses(event(CourseEventTypes.PROFESSOR_ASSIGNED,
                new ProfessorAssigned(COHORT_ID, BASE_ID, USER_ID, "PROFESSOR", USER_ID, WHEN)));

        assertWire(body, "PROFESSOR_ASSIGNED", Set.of("course_cohort_id", "course_base_id",
                "professor_id", "user_id", "role", "assigned_by_user_id", "actor_id", "assigned_at"));
    }

    @Test
    void professorUnassignedTravelsInSnakeCase() throws Exception {
        JsonNode body = publishedOnCourses(event(CourseEventTypes.PROFESSOR_UNASSIGNED,
                new ProfessorUnassigned(COHORT_ID, BASE_ID, USER_ID, USER_ID, WHEN)));

        assertWire(body, "PROFESSOR_UNASSIGNED", Set.of("course_cohort_id", "course_base_id",
                "professor_id", "user_id", "unassigned_by_user_id", "actor_id", "unassigned_at"));
    }

    @Test
    void studentEnrolledTravelsInSnakeCase() throws Exception {
        JsonNode body = publishedOnCourses(event(CourseEventTypes.STUDENT_ENROLLED,
                new StudentEnrolled(ENROLLMENT_ID, COHORT_ID, STUDENT_ID, "ROSTER_MATCH", WHEN)));

        assertWire(body, "STUDENT_ENROLLED", Set.of("enrollment_id", "course_cohort_id",
                "student_id", "user_id", "validation_type", "enrolled_at"));
        assertEquals("2026-09-28T03:30:00Z", body.path("payload").path("enrolled_at").textValue());
    }

    @Test
    void studentUnenrolledTravelsInSnakeCase() throws Exception {
        JsonNode body = publishedOnCourses(event(CourseEventTypes.STUDENT_UNENROLLED,
                new StudentUnenrolled(ENROLLMENT_ID, COHORT_ID, STUDENT_ID,
                        "VOLUNTARY_WITHDRAWAL", USER_ID, WHEN)));

        assertWire(body, "STUDENT_UNENROLLED", Set.of("enrollment_id", "course_cohort_id",
                "student_id", "user_id", "reason", "performed_by_user_id", "actor_id", "unenrolled_at"));
    }

    @Test
    void studentGroupChangedTravelsInSnakeCase() throws Exception {
        JsonNode body = publishedOnCourses(event(CourseEventTypes.STUDENT_GROUP_CHANGED,
                new StudentGroupChanged(ENROLLMENT_ID, COHORT_ID, STUDENT_ID,
                        List.of(UUID.randomUUID()), UUID.randomUUID(), USER_ID, WHEN)));

        assertWire(body, "STUDENT_GROUP_CHANGED", Set.of("enrollment_id", "course_cohort_id",
                "student_id", "previous_group_ids", "target_group_id", "changed_by_user_id", "changed_at"));
    }

    @Test
    void courseCohortArchivedTravelsInSnakeCase() throws Exception {
        JsonNode body = publishedOnCourses(event(CourseEventTypes.COURSE_COHORT_ARCHIVED,
                new CourseCohortArchived(COHORT_ID, BASE_ID, USER_ID, List.of(STUDENT_ID), WHEN,
                        Map.of("PROMOTED", 2L, "CUSTOM_STATUS", 1L), 3L)));

        assertWire(body, "COURSE_COHORT_ARCHIVED",
                Set.of("course_cohort_id", "course_base_id", "actor_id", "user_ids", "archived_at",
                        "final_academic_status_counts", "validated_enrollments"));
        assertTrue(body.path("payload").path("user_ids").isArray());
        assertEquals(STUDENT_ID.toString(), body.path("payload").path("user_ids").get(0).textValue());
        assertEquals(2, body.path("payload").path("final_academic_status_counts").path("PROMOTED").asInt());
        assertEquals(1, body.path("payload").path("final_academic_status_counts").path("CUSTOM_STATUS").asInt());
        assertEquals(3, body.path("payload").path("validated_enrollments").asInt());
    }

    @Test
    void courseCohortAiToggledTravelsInSnakeCase() throws Exception {
        JsonNode body = publishedOnCourses(event(CourseEventTypes.COURSE_COHORT_AI_TOGGLED,
                new CourseCohortAiToggled(COHORT_ID, true, WHEN)));

        assertWire(body, "COURSE_COHORT_AI_TOGGLED",
                Set.of("course_cohort_id", "ai_enabled", "changed_at"));
        assertTrue(body.path("payload").path("ai_enabled").booleanValue());
        assertEquals(COHORT_ID.toString(), body.path("payload").path("course_cohort_id").textValue());
    }

    @Test
    void cohortInvitationsRequestedTravelsInSnakeCaseDownToItsEntries() throws Exception {
        JsonNode body = publishedOnCourses(event(CourseEventTypes.COHORT_INVITATIONS_REQUESTED,
                new CohortInvitationsRequested(UUID.randomUUID(), COHORT_ID, "Programacion IV",
                        604_800L, false, List.of(new InvitationEntry(UUID.randomUUID(), "usuario25@example.com")))));

        assertWire(body, "COHORT_INVITATIONS_REQUESTED", Set.of("batch_id", "course_cohort_id",
                "course_name", "link_ttl_seconds", "resend", "entries"));
        assertEquals(Set.of("roster_entry_id", "email"),
                keys(body.path("payload").path("entries").get(0)));
    }

    // --- notifications.events ----------------------------------------------

    @Test
    void enrollmentRequestPendingTravelsInSnakeCase() throws Exception {
        JsonNode body = publishedOnNotifications(event(CourseEventTypes.ENROLLMENT_REQUEST_PENDING,
                new EnrollmentRequestPending(USER_ID, COHORT_ID, ENROLLMENT_ID, STUDENT_ID, "Solicitud")));

        assertWire(body, "ENROLLMENT_REQUEST_PENDING", Set.of("docente_id", "course_cohort_id",
                "enrollment_id", "requested_by_student_id", "details"));
    }

    @Test
    void theInvitationAlertKeepsTheTemplateVariablesAsTheTemplateNamesThem() throws Exception {
        Map<String, String> variables = Map.of(
                "materia", "Programacion IV", "cantidad", "3", "enlace_panel", "https://app/panel");
        JsonNode body = publishedOnNotifications(event(CourseEventTypes.EMAIL_COHORT_INVITATION_ALERT,
                new EmailCohortInvitationAlert("usuario157@example.com", variables, COHORT_ID.toString())));

        assertWire(body, "EMAIL_COHORT_INVITATION_ALERT", Set.of("to", "variables", "correlation_id"));
        assertEquals(variables.keySet(), keys(body.path("payload").path("variables")));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @SuppressWarnings("unchecked")
    void attachesHeadersFromIncomingRequestContext() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader(IdentityHeaders.REQUEST_ID, "req-12345");
        req.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        when(kafkaTemplate.send(captor.capture())).thenReturn(new CompletableFuture<>());

        publisher.publish("key", event());

        ProducerRecord<String, String> record = captor.getValue();
        assertEquals("req-12345", new String(record.headers().lastHeader("X-Request-Id").value(), StandardCharsets.UTF_8));
        assertEquals("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                new String(record.headers().lastHeader("traceparent").value(), StandardCharsets.UTF_8));
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallbackHeadersWhenNoRequestIdAndBlankTraceparent() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("X-Request-Id", "alt-req-999");
        req.addHeader("traceparent", "   ");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        when(kafkaTemplate.send(captor.capture())).thenReturn(new CompletableFuture<>());

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(null, null, 1, WHEN,
                "tpi-course", TestOrganization.ID, Map.of("course_cohort_id", COHORT_ID));
        publisher.publish("key", envelope);

        ProducerRecord<String, String> record = captor.getValue();
        assertEquals("alt-req-999", new String(record.headers().lastHeader("X-Request-Id").value(), StandardCharsets.UTF_8));
        String traceparent = new String(record.headers().lastHeader("traceparent").value(), StandardCharsets.UTF_8);
        assertTrue(traceparent.startsWith("00-"));
        assertEquals("", new String(record.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8));
        assertNotNull(record.headers().lastHeader("eventId").value());
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallbackWhenNoHeadersAtAllInRequestContext() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader(IdentityHeaders.REQUEST_ID, "   ");
        req.addHeader("X-Request-Id", "   ");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        when(kafkaTemplate.send(captor.capture())).thenReturn(new CompletableFuture<>());

        publisher.publish("key", event());

        ProducerRecord<String, String> record = captor.getValue();
        assertNotNull(record.headers().lastHeader("X-Request-Id").value());
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallbackWhenHeadersAreCompletelyAbsentInRequest() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        when(kafkaTemplate.send(captor.capture())).thenReturn(new CompletableFuture<>());

        publisher.publish("key", event());

        ProducerRecord<String, String> record = captor.getValue();
        assertNotNull(record.headers().lastHeader("X-Request-Id").value());
    }

    @Test
    void correctsAllZeroTraceIdAndParentId() {
        byte[] zeroTrace = new byte[16];
        byte[] zeroParent = new byte[8];
        String traceparent = publisher.generateTraceparent(zeroTrace, zeroParent);

        assertEquals("00-00000000000000000000000000000001-0000000000000001-01", traceparent);
        assertTrue(publisher.isAllZero(new byte[10]));
        assertFalse(publisher.isAllZero(new byte[]{0, 0, 1, 0}));
    }

    @Test
    @SuppressWarnings("unchecked")
    void attachesOrganizationIdHeaderWhenPresent() {
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
        UUID orgId = TestOrganization.ID;
        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                UUID.randomUUID(), "TEST_EVENT", 1, WHEN, "tema-02-cursos", orgId,
                Map.of("course_cohort_id", COHORT_ID));

        publisher.publish("key", envelope);

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, String> record = recordCaptor.getValue();

        assertNotNull(record.headers().lastHeader("organization_id"));
        assertEquals(orgId.toString(),
                new String(record.headers().lastHeader("organization_id").value(), StandardCharsets.UTF_8));
    }
}
