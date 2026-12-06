package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.services.courseParameter.BackofficeParameterCache;
import ar.edu.utn.frc.tup.p4.support.KafkaInboxTestExecutor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Verifies organization routing in Backoffice parameter events. */
@ExtendWith(MockitoExtension.class)
class GlobalConfigurationChangedConsumerTest {

    private static final UUID ORGANIZATION_A = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    @Mock
    private BackofficeParameterCache cache;

    private GlobalConfigurationChangedConsumer consumer() {
        return new GlobalConfigurationChangedConsumer(new KafkaEventWire(), cache,
                KafkaInboxTestExecutor.executingEffects());
    }

    @Test
    void organizationEventPassesTheEnvelopeOrganizationToTheCache() {
        consumer().consume(event("COURSE", "PAR-12", 5, ORGANIZATION_A));

        verify(cache).applyGlobalConfigurationChanged(ORGANIZATION_A, "PAR-12", "COURSE", 5, 7);
    }

    @Test
    void platformEventPassesNullOrganizationToInvalidateAllOrganizationValues() {
        consumer().consume(event("COURSE", "PAR-12", 5, null));

        verify(cache).applyGlobalConfigurationChanged(null, "PAR-12", "COURSE", 5, 7);
    }

    @Test
    void courseDefinitionEventInvalidatesTheMatchingOrganizationSnapshot() {
        String message = """
                {
                  "event_id":"4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type":"PARAMETER_DEFINITION_CREATED",
                  "event_version":1,
                  "timestamp":"2026-10-16T12:00:00Z",
                  "producer":"tema-12-backoffice-service",
                  "organization_id":"%s",
                  "payload":{
                    "param_key":"org.course.minimum_age",
                    "parameter_type":"COURSE",
                    "value_type":"INTEGER",
                    "default_value":18,
                    "version":1
                  }
                }
                """.formatted(ORGANIZATION_A);

        consumer().consume(message);

        verify(cache).invalidateCourseDefaults(ORGANIZATION_A);
    }

    @Test
    void ignoresSystemAndUnrelatedEvents() {
        consumer().consume(event("SYSTEM", "PAR-10", 20, ORGANIZATION_A));
        consumer().consume(event("COURSE_PARAMETER_CREATED", "PAR-12", 5, ORGANIZATION_A));

        verify(cache, never()).applyGlobalConfigurationChanged(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
        verify(cache, never()).invalidateCourseDefaults(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void throwsOnUnsupportedEventVersion() {
        String message = """
                {
                  "event_id":"4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type":"GLOBAL_CONFIGURATION_CHANGED",
                  "event_version":99,
                  "timestamp":"2026-10-16T12:00:00Z",
                  "producer":"tema-12-backoffice-service",
                  "payload":{"param_key":"PAR-12","parameter_type":"COURSE","value":5,"version":7}
                }
                """;

        assertThrows(IllegalArgumentException.class, () -> consumer().consume(message));
    }

    @Test
    void throwsOnInvalidJsonEnvelope() {
        assertThrows(IllegalArgumentException.class, () -> consumer().consume("invalid-json"));
    }

    @Test
    void throwsOnNullPayload() {
        String message = """
                {
                  "event_id":"4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type":"GLOBAL_CONFIGURATION_CHANGED",
                  "event_version":1,
                  "timestamp":"2026-10-16T12:00:00Z",
                  "producer":"tema-12-backoffice-service",
                  "payload":null
                }
                """;

        assertThrows(IllegalArgumentException.class, () -> consumer().consume(message));
    }

    @Test
    void throwsOnMalformedPayload() {
        String message = """
                {
                  "event_id":"4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type":"GLOBAL_CONFIGURATION_CHANGED",
                  "event_version":1,
                  "timestamp":"2026-10-16T12:00:00Z",
                  "producer":"tema-12-backoffice-service",
                  "payload":"not-an-object"
                }
                """;

        assertThrows(IllegalArgumentException.class, () -> consumer().consume(message));
    }

    private String event(String parameterType, String key, int value, UUID organizationId) {
        String organizationField = organizationId == null
                ? "" : "\"organization_id\": \"" + organizationId + "\",";
        return """
                {
                  "event_id":"4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type":"GLOBAL_CONFIGURATION_CHANGED",
                  "event_version":1,
                  "timestamp":"2026-10-16T12:00:00Z",
                  "producer":"tema-12-backoffice-service",
                  %s
                  "payload":{"param_key":"%s","parameter_type":"%s","value":%d,"version":7}
                }
                """.formatted(organizationField, key, parameterType, value);
    }
}
