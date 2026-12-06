package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.events.EventEnvelope;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Event fixtures follow the actual creation/change payloads and the strict envelope. */
class DynamicParameterListenerTest {

    private static final UUID ORG_A = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID ORG_B = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    private final ParameterCatalog catalog = new ParameterCatalog();
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final DynamicParameterCache cache = new DynamicParameterCache(catalog, mock(ParameterDiagnostics.class));
    private final DynamicParameterListener listener = new DynamicParameterListener(catalog, cache);
    private final Acknowledgment acknowledgment = mock(Acknowledgment.class);

    @Test
    void creationReadsDefaultValueAndChangeReadsValue() throws Exception {
        listener.onMessage(event("PARAMETER_DEFINITION_CREATED", """
                {"param_key":"t10.rules.max_depth","parameter_type":"SYSTEM","version":1,"default_value":3}
                """), acknowledgment);
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 5)).isEqualTo(3);
        listener.onMessage(organizationEvent(ORG_A, """
                {"param_key":"t10.rules.max_depth","parameter_type":"SYSTEM","version":2,"value":7}
                """), acknowledgment);
        assertThat(inOrganization(ORG_A)).isEqualTo(7);
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 5)).isEqualTo(3);
    }

    @Test
    void unrelatedKeysAndEventTypesAreAcknowledgedWithoutRequiringTheirPayloadSchema() throws Exception {
        listener.onMessage(event("GLOBAL_CONFIGURATION_CHANGED", "{\"param_key\":\"PAR-09\"}"), acknowledgment);
        verify(acknowledgment).acknowledge();
        listener.onMessage(event("GLOBAL_CONFIGURATION_CHANGED", "{\"param_key\":\"t10.unknown.value\"}"),
                mock(Acknowledgment.class));
        listener.onMessage(event("OTHER_EVENT", "{}"), mock(Acknowledgment.class));
    }

    @Test
    void malformedEnvelopeDoesNotAcknowledgeAndUsesTheNonretryableDltPath() {
        assertThatThrownBy(() -> listener.onMessage("{}", acknowledgment))
                .isInstanceOf(NonRetryableEventException.class);
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void malformedKnownMetadataDoesNotAcknowledge() throws Exception {
        String json = event("GLOBAL_CONFIGURATION_CHANGED", """
                {"param_key":"t10.rules.max_depth","parameter_type":"COURSE","version":1,"value":3}
                """);
        assertThatThrownBy(() -> listener.onMessage(json, acknowledgment))
                .isInstanceOf(NonRetryableEventException.class);
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void invalidBusinessValueFallsBackAndAcknowledges() throws Exception {
        listener.onMessage(organizationEvent(ORG_A, """
                {"param_key":"t10.rules.max_depth","parameter_type":"SYSTEM","version":1,"value":"3"}
                """), acknowledgment);
        assertThat(inOrganization(ORG_A)).isEqualTo(5);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void camelCaseEnvelopeIsRejected() throws Exception {
        String json = event("OTHER_EVENT", "{}").replace("event_id", "eventId");
        assertThatThrownBy(() -> listener.onMessage(json, acknowledgment))
                .isInstanceOf(NonRetryableEventException.class);
    }

    @Test
    void camelCasePayloadKeyIsNotAnAlias() throws Exception {
        String json = event("GLOBAL_CONFIGURATION_CHANGED", """
                {"paramKey":"t10.rules.max_depth","parameter_type":"SYSTEM","version":1,"value":3}
                """);
        assertThatThrownBy(() -> listener.onMessage(json, acknowledgment))
                .isInstanceOf(NonRetryableEventException.class);
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void ignoresADifferentProducerBeforeInterpretingItsPayload() throws Exception {
        String json = event("GLOBAL_CONFIGURATION_CHANGED", "{}").replace("tema-12-backoffice-service", "other-service");
        listener.onMessage(json, acknowledgment);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anEventForOrganizationAChangesNeitherOrganizationBNorThePlatformDefault() throws Exception {
        listener.onMessage(event("PARAMETER_DEFINITION_CREATED", """
                {"param_key":"t10.rules.max_depth","parameter_type":"SYSTEM","version":1,"default_value":4}
                """), acknowledgment);

        listener.onMessage(organizationEvent(ORG_A, """
                {"param_key":"t10.rules.max_depth","parameter_type":"SYSTEM","version":2,"value":9}
                """), acknowledgment);

        assertThat(inOrganization(ORG_A)).isEqualTo(9);
        assertThat(inOrganization(ORG_B)).isEqualTo(4);
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 5)).isEqualTo(4);
    }

    @Test
    void aPlatformEventChangesTheDefaultButNotAnOrganizationOverride() throws Exception {
        listener.onMessage(organizationEvent(ORG_A, """
                {"param_key":"t10.rules.max_depth","parameter_type":"SYSTEM","version":2,"value":9}
                """), acknowledgment);

        listener.onMessage(event("PARAMETER_DEFINITION_CREATED", """
                {"param_key":"t10.rules.max_depth","parameter_type":"SYSTEM","version":3,"default_value":6}
                """), acknowledgment);

        assertThat(inOrganization(ORG_A)).isEqualTo(9);
        assertThat(inOrganization(ORG_B)).isEqualTo(6);
    }

    @Test
    void anOverrideWithoutOrganizationGoesToTheDltInsteadOfOverwritingEveryOrganization() throws Exception {
        String json = event("GLOBAL_CONFIGURATION_CHANGED", """
                {"param_key":"t10.rules.max_depth","parameter_type":"SYSTEM","version":2,"value":7}
                """);

        assertThatThrownBy(() -> listener.onMessage(json, acknowledgment))
                .isInstanceOf(NonRetryableEventException.class);

        verify(acknowledgment, never()).acknowledge();
        assertThat(inOrganization(ORG_A)).isEqualTo(5);
    }

    private int inOrganization(UUID organizationId) {
        return com.utn.tpi.roadmap.common.organization.OrganizationContext.withOrganization(organizationId,
                () -> cache.integer(ParameterCatalog.MAX_DEPTH, 5));
    }

    private String organizationEvent(UUID organizationId, String payload) throws Exception {
        return mapper.writeValueAsString(new EventEnvelope<>(UUID.randomUUID(), "GLOBAL_CONFIGURATION_CHANGED", 1,
                Instant.now(), "tema-12-backoffice-service", organizationId, mapper.readTree(payload),
                java.util.Map.of()));
    }

    /** Serializes the existing envelope rather than a second competing format. */
    private String event(String type, String payload) throws Exception {
        return mapper.writeValueAsString(new EventEnvelope<>(UUID.randomUUID(), type, 1, Instant.now(),
                "tema-12-backoffice-service", mapper.readTree(payload)));
    }
}
