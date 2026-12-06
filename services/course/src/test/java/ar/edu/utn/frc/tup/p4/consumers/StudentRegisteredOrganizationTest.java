package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.StudentRegistered;
import ar.edu.utn.frc.tup.p4.events.UserEventTypes;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.support.KafkaInboxTestExecutor;
import ar.edu.utn.frc.tup.p4.services.enrollment.StudentRegistrationEnroller;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/** Verifies event tenancy is present for the entire registration call. */
class StudentRegisteredOrganizationTest {

    @Test
    void usesTheOrganizationFromTheEnvelopeAndRestoresTheThread() {
        UUID uba = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        KafkaEventWire wire = new KafkaEventWire();
        StudentRegistrationEnroller enroller = mock(StudentRegistrationEnroller.class);
        AtomicReference<UUID> seen = new AtomicReference<>();
        doAnswer(invocation -> {
            seen.set(OrganizationScope.current());
            return java.util.Optional.empty();
        }).when(enroller).enroll(any());
        StudentRegisteredConsumer consumer = new StudentRegisteredConsumer(wire, enroller,
                KafkaInboxTestExecutor.executingEffects());
        EventEnvelope<StudentRegistered> event = new EventEnvelope<>(UUID.randomUUID(),
                UserEventTypes.STUDENT_REGISTERED, UserEventTypes.STUDENT_REGISTERED_VERSION,
                Instant.now(), UserEventTypes.EVENT_PRODUCER, uba,
                new StudentRegistered(UUID.randomUUID(), "B-1", "M10UBA01", null));

        consumer.consume(wire.serialize(event));

        assertEquals(uba, seen.get());
        assertNull(OrganizationScope.current());
    }
}
