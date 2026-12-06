package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.support.KafkaInboxTestExecutor;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.StudentRegistered;
import ar.edu.utn.frc.tup.p4.services.enrollment.StudentRegistrationEnroller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Verifies the contract agreed with the users team for STUDENT-REGISTERED. */
@ExtendWith(MockitoExtension.class)
class StudentRegisteredConsumerTest {

    /** Student announced by the users service. */
    private static final String USER_ID = "9f1c2a4e-1111-2222-3333-444455556666";

    /** Registration enroller invoked by the consumer. */
    @Mock
    private StudentRegistrationEnroller registrationEnroller;

    /**
     * Builds the consumer with the production Kafka wire format.
     * @return consumer under test
     */
    private StudentRegisteredConsumer consumer() {
        return new StudentRegisteredConsumer(new KafkaEventWire(), registrationEnroller,
                KafkaInboxTestExecutor.executingEffects());
    }

    // trace_id and registered_at are not in the records: every test also proves
    // that a field the contract does not declare is ignored.
    private String envelope(String eventType, int version) {
        return """
                {
                  "event_id": "4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type": "%s",
                  "event_version": %d,
                  "timestamp": "2026-09-27T05:00:00Z",
                  "producer": "tema-01-users",
                  "organization_id": "%s",
                  "trace_id": "t-1",
                  "payload": {
                    "registered_at": "2026-09-27T05:00:00Z",
                    "user_id": "%s",
                    "student_number": "412345",
                    "invitation_code": "ABC123",
                    "institutional_email": "usuario140@example.com"
                  }
                }
                """.formatted(eventType, version, TestOrganization.ID, USER_ID);
    }

    @Test
    void enrollsTheStudentCarriedByTheRegistrationEvent() {
        consumer().consume(envelope("STUDENT_REGISTERED", 1));

        ArgumentCaptor<StudentRegistered> captor =
                ArgumentCaptor.forClass(StudentRegistered.class);
        verify(registrationEnroller).enroll(captor.capture());
        StudentRegistered payload = captor.getValue();
        assertEquals(UUID.fromString(USER_ID), payload.userId());
        assertEquals("412345", payload.studentNumber());
        assertEquals("ABC123", payload.invitationCode());
        assertEquals("usuario140@example.com", payload.institutionalEmail());
    }

    @Test
    void rejectsARegistrationWithoutOrganizationInsteadOfAssumingOne() {
        StudentRegisteredConsumer consumer = consumer();
        String message = envelope("STUDENT_REGISTERED", 1)
                .replace("\"organization_id\": \"" + TestOrganization.ID + "\",", "");

        assertThrows(IllegalArgumentException.class, () -> consumer.consume(message));
        verify(registrationEnroller, never()).enroll(any());
    }

    @Test
    void ignoresOtherEventTypesCarriedByTheSharedTopic() {
        consumer().consume(envelope("USER-DEACTIVATED", 1));

        verify(registrationEnroller, never()).enroll(any());
    }

    @Test
    void rejectsAnUnsupportedContractVersion() {
        StudentRegisteredConsumer consumer = consumer();
        String message = envelope("STUDENT_REGISTERED", 99);

        assertThrows(IllegalArgumentException.class, () -> consumer.consume(message));
        verify(registrationEnroller, never()).enroll(any());
    }

    @Test
    void rejectsAMessageThatIsNotAValidEnvelope() {
        StudentRegisteredConsumer consumer = consumer();

        assertThrows(IllegalArgumentException.class, () -> consumer.consume("no soy json"));
        verify(registrationEnroller, never()).enroll(any());
    }

    @Test
    void rejectsAMessageWithNullPayload() {
        String msg = """
                {
                  "event_id": "4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type": "STUDENT_REGISTERED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T05:00:00Z",
                  "producer": "tema-01-users",
                  "organization_id": "%s",
                  "payload": null
                }
                """;
        StudentRegisteredConsumer consumer = consumer();
        assertThrows(IllegalArgumentException.class, () -> consumer.consume(msg));
    }

    @Test
    void rejectsAMessageWithMalformedPayload() {
        String msg = """
                {
                  "event_id": "4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type": "STUDENT_REGISTERED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T05:00:00Z",
                  "producer": "tema-01-users",
                  "organization_id": "%s",
                  "payload": "not-an-object"
                }
                """;
        StudentRegisteredConsumer consumer = consumer();
        assertThrows(IllegalArgumentException.class, () -> consumer.consume(msg));
    }
}
