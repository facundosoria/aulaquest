package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.ParameterCatalogDeclaredPayload;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the external catalog publication contract owned by Courses. */
@ExtendWith(MockitoExtension.class)
class ParameterCatalogPublisherTest {

    @Mock
    private OutboxEventPublisher eventPublisher;

    @Test
    void publishesCompleteCatalogUsingAgreedTopicKeyAndProducer() {
        KafkaIntegrationProperties properties = properties();
        when(eventPublisher.publishGlobalTo(any(String.class), any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        ParameterCatalogPublisher publisher = publisher(properties);

        publisher.publishOnStartup();

        ArgumentCaptor<EventEnvelope<?>> events = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(eventPublisher).publishGlobalTo(eq("courses.events"), eq("T02_COURSES"), events.capture());
        EventEnvelope<?> event = events.getValue();
        assertEquals("PARAMETER_CATALOG_DECLARED", event.eventType());
        assertEquals(1, event.eventVersion());
        assertEquals("tema-02-cursos", event.producer());
        assertNull(event.organizationId(), "the catalogue is platform-wide and carries no organization");
        ParameterCatalogDeclaredPayload payload = (ParameterCatalogDeclaredPayload) event.payload();
        assertEquals("T02_COURSES", payload.ownerMicroservice());
        assertEquals(ParameterCatalog.CATALOG_VERSION, payload.catalogVersion());
        assertTrue(payload.parameters().isEmpty());
    }

    @Test
    void skipsPublicationWhenExplicitlyDisabled() {
        KafkaIntegrationProperties properties = properties();
        properties.setParametersCatalogEnabled(false);

        publisher(properties).publishOnStartup();

        verify(eventPublisher, never()).publishGlobalTo(any(String.class), any(String.class), any(EventEnvelope.class));
    }

    private ParameterCatalogPublisher publisher(KafkaIntegrationProperties properties) {
        return new ParameterCatalogPublisher(new ParameterCatalog(), eventPublisher, properties);
    }

    private KafkaIntegrationProperties properties() {
        KafkaIntegrationProperties properties = new KafkaIntegrationProperties();
        properties.setRetryAttempts(1);
        properties.setRetryBackoffMs(0);
        return properties;
    }
}
