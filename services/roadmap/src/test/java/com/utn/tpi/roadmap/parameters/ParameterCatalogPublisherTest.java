package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Checks the actual serialized startup event and observes delayed producer failures. */
class ParameterCatalogPublisherTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<Object, Object> kafka = mock(KafkaTemplate.class);
    private final ParameterDiagnostics diagnostics = mock(ParameterDiagnostics.class);

    @Test
    void publishesSixFieldEnvelopeWithDomainTopicExplicitKeyAndNoOrganization() throws Exception {
        when(kafka.send(anyString(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));
        publisher("configured.domain.events").publishNow();
        var body = ArgumentCaptor.forClass(Object.class);
        verify(kafka).send(eq("configured.domain.events"), eq("T10_ROADMAP"), body.capture());
        var event = mapper.readTree(body.getValue().toString());
        assertThat(event.size()).isEqualTo(6);
        assertThat(event.path("event_type").asText()).isEqualTo("PARAMETER_CATALOG_DECLARED");
        assertThat(event.path("event_version").intValue()).isEqualTo(1);
        assertThat(event.path("producer").asText()).isEqualTo("configured-producer");
        assertThat(event.path("payload").path("owner_microservice").asText()).isEqualTo("T10_ROADMAP");
        assertThat(event.path("payload").path("parameters").size()).isEqualTo(2);
        assertThat(event.has("eventId")).isFalse();
        assertThat(body.getValue().toString()).doesNotContain("organization_id");
    }

    @Test
    void recordsAnAsynchronousFailureAndDoesNotFailStartup() {
        var future = new CompletableFuture<SendResult<Object, Object>>();
        when(kafka.send(anyString(), any(), any())).thenReturn(future);
        assertThatCode(() -> publisher("roadmap.events").publishNow()).doesNotThrowAnyException();
        future.completeExceptionally(new IllegalStateException("broker unavailable"));
        verify(diagnostics).warn("publish-failed");
    }

    @Test
    void recordsSynchronousFailureAndSkipsAnEmptyTopic() {
        when(kafka.send(anyString(), any(), any())).thenThrow(new IllegalStateException("unavailable"));
        assertThatCode(() -> publisher("roadmap.events").publishNow()).doesNotThrowAnyException();
        verify(diagnostics).warn("publish-failed");
        publisher(" ").publishNow();
        verify(kafka, never()).send(eq(" "), any(), any());
        verify(diagnostics).warn("topic-empty");
    }

    @Test
    void retriesAfterASynchronousFailureUntilKafkaConfirms() {
        when(kafka.send(anyString(), any(), any()))
                .thenThrow(new IllegalStateException("unavailable"))
                .thenReturn(CompletableFuture.completedFuture(null));
        ParameterCatalogPublisher publisher = publisher("roadmap.events");

        publisher.publishNow();
        publisher.retryUntilDeclared();
        publisher.retryUntilDeclared();

        verify(kafka, times(2)).send(anyString(), any(), any());
    }

    @Test
    void retriesAfterAnAsynchronousFailure() {
        var failed = new CompletableFuture<SendResult<Object, Object>>();
        when(kafka.send(anyString(), any(), any())).thenReturn(failed)
                .thenReturn(CompletableFuture.completedFuture(null));
        ParameterCatalogPublisher publisher = publisher("roadmap.events");
        publisher.publishNow();
        failed.completeExceptionally(new IllegalStateException("broker unavailable"));

        publisher.retryUntilDeclared();

        verify(kafka, times(2)).send(anyString(), any(), any());
    }

    @Test
    void doesNotPublishAgainOnceKafkaConfirmed() {
        when(kafka.send(anyString(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));
        ParameterCatalogPublisher publisher = publisher("roadmap.events");

        publisher.publishNow();
        publisher.retryUntilDeclared();

        verify(kafka, times(1)).send(anyString(), any(), any());
    }

    @Test
    void doesNotOverlapAttemptsWhileASendIsInFlight() {
        when(kafka.send(anyString(), any(), any())).thenReturn(new CompletableFuture<>());
        ParameterCatalogPublisher publisher = publisher("roadmap.events");

        publisher.publishNow();
        publisher.retryUntilDeclared();

        verify(kafka, times(1)).send(anyString(), any(), any());
    }

    @Test
    void anEmptyTopicIsNotRetried() {
        ParameterCatalogPublisher publisher = publisher(" ");

        publisher.publishNow();
        publisher.retryUntilDeclared();

        verify(diagnostics, times(1)).warn("topic-empty");
    }

    @Test
    void aSerializationFailureIsNotRetried() throws Exception {
        ObjectMapper failing = mock(ObjectMapper.class);
        when(failing.writeValueAsString(any())).thenThrow(new JsonParseException(null, "broken"));
        ParameterCatalogPublisher publisher = new ParameterCatalogPublisher(new ParameterCatalog(), failing, kafka,
                "roadmap.events", "configured-producer", diagnostics);

        publisher.publishNow();
        publisher.retryUntilDeclared();

        verify(diagnostics, times(1)).warn("publish-failed");
        verify(kafka, never()).send(anyString(), any(), any());
    }

    @Test
    void everyAttemptKeepsTheEventIdSoConsumersCanDropADuplicate() throws Exception {
        when(kafka.send(anyString(), any(), any()))
                .thenThrow(new IllegalStateException("unavailable"))
                .thenReturn(CompletableFuture.completedFuture(null));
        ParameterCatalogPublisher publisher = publisher("roadmap.events");

        publisher.publishNow();
        publisher.retryUntilDeclared();

        var bodies = ArgumentCaptor.forClass(Object.class);
        verify(kafka, times(2)).send(anyString(), any(), bodies.capture());
        assertThat(mapper.readTree(bodies.getAllValues().get(0).toString()).path("event_id"))
                .isEqualTo(mapper.readTree(bodies.getAllValues().get(1).toString()).path("event_id"));
    }

    /** Uses caller-supplied transport configuration, not a second domain topic. */
    private ParameterCatalogPublisher publisher(String topic) {
        return new ParameterCatalogPublisher(new ParameterCatalog(), mapper, kafka, topic,
                "configured-producer", diagnostics);
    }
}
