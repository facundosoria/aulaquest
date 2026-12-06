package com.utn.tpi.roadmap.events;

import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.kafka.support.Acknowledgment;

import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * GLOBAL_CONFIGURATION_CHANGED invalida la clave; el tipo ajeno se ignora y
 * se confirma; lo malformado va a DLT ({@link NonRetryableEventException}).
 */
class ParRefreshListenerTest {

    /** Parámetro cambiado en el evento. */
    private static final String PARAM_KEY = "PAR-09";

    /** Cliente de parámetros simulado. */
    private ParCatalogClient parameters;

    /** Confirmación manual simulada. */
    private Acknowledgment ack;

    /** Listener bajo prueba. */
    private ParRefreshListener listener;

    @BeforeEach
    void setUp() {
        parameters = mock(ParCatalogClient.class);
        ack = mock(Acknowledgment.class);
        StaticMessageSource messages = new StaticMessageSource();
        messages.addMessage("error.event.envelope-invalid", Locale.getDefault(), "envelope {0}");
        messages.addMessage("error.event.type-unknown", Locale.getDefault(), "tipo {0} {1}");
        messages.addMessage("error.event.payload-invalid", Locale.getDefault(), "payload {0}");
        listener = new ParRefreshListener(parameters, messages);
    }

    @Test
    @DisplayName("Cambio de configuración invalida la clave y confirma")
    void configurationChangedInvalidatesTheKey() {
        String json = """
                {
                  "event_id": "%s", "event_type": "GLOBAL_CONFIGURATION_CHANGED",
                  "event_version": 1,
                  "timestamp": "2026-09-24T10:10:00Z", "producer": "tema-12-backoffice-service",
                  "payload": {"param_key": "PAR-09", "version": 2, "previousVersion": 1}
                }
                """.formatted(UUID.randomUUID());

        assertDoesNotThrow(() -> listener.onMessage(json, ack));

        verify(parameters).invalidate(null, PARAM_KEY);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("Un evento de una organización invalida solo la clave de esa organización")
    void organizationEventInvalidatesOnlyThatOrganization() {
        UUID organizationId = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
        String json = """
                {
                  "event_id": "%s", "event_type": "GLOBAL_CONFIGURATION_CHANGED",
                  "event_version": 1, "organization_id": "%s",
                  "timestamp": "2026-09-24T10:10:00Z", "producer": "tema-12-backoffice-service",
                  "payload": {"param_key": "PAR-09", "version": 2}
                }
                """.formatted(UUID.randomUUID(), organizationId);

        listener.onMessage(json, ack);

        verify(parameters).invalidate(organizationId, PARAM_KEY);
        verify(parameters, never()).invalidate(null, PARAM_KEY);
        verify(ack).acknowledge();
    }

    @Test
    void dynamicRoadmapChangeDoesNotInvalidateTheParCache() {
        String json = """
                {"event_id":"%s","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "timestamp":"2026-10-23T12:00:00Z","producer":"tema-12-backoffice-service",
                 "payload":{"param_key":"t10.rules.max_depth","parameter_type":"SYSTEM","value":3,"version":2}}
                """.formatted(UUID.randomUUID());
        listener.onMessage(json, ack);
        org.mockito.Mockito.verifyNoInteractions(parameters);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("Tipo desconocido se ignora y se confirma")
    void unknownTypeIsIgnored() {
        String json = """
                {
                  "event_id": "%s", "event_type": "ALGO_NUEVO",
                  "event_version": 1,
                  "timestamp": "2026-09-24T10:10:00Z", "producer": "tema-12-backoffice-service",
                  "payload": {"param_key": "PAR-09"}
                }
                """.formatted(UUID.randomUUID());

        assertDoesNotThrow(() -> listener.onMessage(json, ack));

        verify(parameters, never()).invalidate(any(), any());
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("Mensaje vacío va a DLT sin confirmar en el listener")
    void emptyMessageGoesToDlt() {
        assertThrows(NonRetryableEventException.class, () -> listener.onMessage(null, ack));

        verify(parameters, never()).invalidate(any(), any());
        verify(ack, never()).acknowledge();
    }

    @Test
    @DisplayName("Envelope sin eventVersion va a DLT")
    void envelopeWithoutVersionGoesToDlt() {
        String json = """
                {"event_type": "GLOBAL_CONFIGURATION_CHANGED", "payload": {"paramKey": "PAR-09"}}
                """;

        assertThrows(NonRetryableEventException.class, () -> listener.onMessage(json, ack));

        verify(parameters, never()).invalidate(any(), any());
        verify(ack, never()).acknowledge();
    }

    @Test
    @DisplayName("Sin paramKey se ignora y se confirma")
    void missingParamKeyIsIgnored() {
        String json = """
                {
                  "event_id": "%s", "event_type": "GLOBAL_CONFIGURATION_CHANGED",
                  "event_version": 1,
                  "timestamp": "2026-09-24T10:10:00Z", "producer": "tema-12-backoffice-service",
                  "payload": {"version": 2}
                }
                """.formatted(UUID.randomUUID());

        assertDoesNotThrow(() -> listener.onMessage(json, ack));

        verify(parameters, never()).invalidate(any(), any());
        verify(ack).acknowledge();
    }
}
