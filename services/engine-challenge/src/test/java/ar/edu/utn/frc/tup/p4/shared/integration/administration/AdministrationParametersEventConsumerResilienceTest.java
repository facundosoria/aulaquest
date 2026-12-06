package ar.edu.utn.frc.tup.p4.shared.integration.administration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * Resilience, schema variation, and poison pill unit tests for
 * {@link AdministrationParametersEventConsumer}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class AdministrationParametersEventConsumerResilienceTest {

    private static final String PRODUCER = "tema-12-backoffice-service";
    private static final String CONFIG_EVENT = "GLOBAL_CONFIGURATION_CHANGED";
    private static final String DEF_EVENT = "PARAMETER_DEFINITION_CREATED";

    private ObjectMapper objectMapper;

    @Mock
    private ParameterCache parameterCache;

    private AdministrationParametersEventConsumer consumer;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        consumer = new AdministrationParametersEventConsumer(objectMapper, parameterCache);
    }

    @Test
    @DisplayName("onConfigurationChanged ignores malformed JSON without throwing")
    void ignoresMalformedJson() {
        consumer.onConfigurationChanged("{not-a-valid-json");

        verify(parameterCache, never()).update(any(), any(), anyInt());
    }

    @Test
    @DisplayName("onConfigurationChanged ignores non-object JSON payloads")
    void ignoresNonObjectJson() {
        consumer.onConfigurationChanged("[\"element1\", \"element2\"]");

        verify(parameterCache, never()).update(any(), any(), anyInt());
    }

    @Test
    @DisplayName("onConfigurationChanged ignores unsupported event types")
    void ignoresUnsupportedEventType() {
        String json = "{\"event_id\":\"evt-1\",\"producer\":\"" + PRODUCER
                + "\",\"event_type\":\"UNKNOWN_EVENT\",\"event_version\":1,\"payload\":{}}";

        consumer.onConfigurationChanged(json);

        verify(parameterCache, never()).update(any(), any(), anyInt());
    }

    @Test
    @DisplayName("onConfigurationChanged ignores foreign producers")
    void ignoresForeignProducer() {
        String json = "{\"event_id\":\"evt-2\",\"producer\":\"tema-01-gateway\""
                + ",\"event_type\":\"" + CONFIG_EVENT + "\",\"event_version\":1,\"payload\":{}}";

        consumer.onConfigurationChanged(json);

        verify(parameterCache, never()).update(any(), any(), anyInt());
    }

    @Test
    @DisplayName("onConfigurationChanged ignores unsupported envelope versions")
    void ignoresUnsupportedEnvelopeVersion() {
        String json = "{\"event_id\":\"evt-3\",\"producer\":\"" + PRODUCER
                + "\",\"event_type\":\"" + CONFIG_EVENT + "\",\"event_version\":2,\"payload\":{}}";

        consumer.onConfigurationChanged(json);

        verify(parameterCache, never()).update(any(), any(), anyInt());
    }

    @Test
    @DisplayName("onConfigurationChanged ignores payloads without parameter key")
    void ignoresPayloadWithoutParamKey() {
        String json = "{\"event_id\":\"evt-4\",\"producer\":\"" + PRODUCER
                + "\",\"event_type\":\"" + CONFIG_EVENT
                + "\",\"event_version\":1,\"payload\":{\"version\":1,\"value\":\"val\"}}";

        consumer.onConfigurationChanged(json);

        verify(parameterCache, never()).update(any(), any(), anyInt());
    }

    @Test
    @DisplayName("onConfigurationChanged processes param_key with value successfully")
    void processesParamKeyWithValue() {
        String json = "{\"event_id\":\"evt-5\",\"producer\":\"" + PRODUCER
                + "\",\"event_type\":\"" + CONFIG_EVENT
                + "\",\"event_version\":1,\"payload\":{\"param_key\":\"max_attempts\","
                + "\"version\":1,\"value\":5}}";

        consumer.onConfigurationChanged(json);

        verify(parameterCache).update(isNull(), eq("max_attempts"), any(), eq(1));
    }

    @Test
    @DisplayName("onConfigurationChanged accepts legacy key and new_value fallback")
    void processesLegacyKeyWithNewValueFallback() {
        String json = "{\"event_id\":\"evt-6\",\"producer\":\"" + PRODUCER
                + "\",\"event_type\":\"" + CONFIG_EVENT
                + "\",\"event_version\":1,\"payload\":{\"key\":\"session_timeout\","
                + "\"version\":2,\"new_value\":3600}}";

        consumer.onConfigurationChanged(json);

        verify(parameterCache).update(isNull(), eq("session_timeout"), any(), eq(2));
    }

    @Test
    @DisplayName("onConfigurationChanged processes PARAMETER_DEFINITION_CREATED with default_value")
    void processesDefinitionCreatedWithDefaultValue() {
        String json = "{\"event_id\":\"evt-7\",\"producer\":\"" + PRODUCER
                + "\",\"event_type\":\"" + DEF_EVENT
                + "\",\"event_version\":1,\"payload\":{\"param_key\":\"feature_flag_x\","
                + "\"version\":1,\"default_value\":true}}";

        consumer.onConfigurationChanged(json);

        verify(parameterCache).update(isNull(), eq("feature_flag_x"), any(), eq(1));
    }

    @Test
    @DisplayName("onConfigurationChanged discards duplicates idempotently")
    void discardsDuplicateEventIdempotently() {
        String json = "{\"event_id\":\"evt-dup-1\",\"producer\":\"" + PRODUCER
                + "\",\"event_type\":\"" + CONFIG_EVENT
                + "\",\"event_version\":1,\"payload\":{\"param_key\":\"cooldown_period\","
                + "\"version\":1,\"value\":30}}";

        consumer.onConfigurationChanged(json);
        consumer.onConfigurationChanged(json);

        // Update must be invoked exactly once
        verify(parameterCache).update(isNull(), eq("cooldown_period"), any(), eq(1));
    }

    @Test
    @DisplayName("onConfigurationChanged ignores payloads missing version or version less than 1")
    void ignoresMissingOrInvalidVersion() {
        String json = "{\"event_id\":\"evt-no-ver\",\"producer\":\"" + PRODUCER
                + "\",\"event_type\":\"" + CONFIG_EVENT
                + "\",\"event_version\":1,\"payload\":{\"param_key\":\"threshold\","
                + "\"version\":0,\"value\":10}}";

        consumer.onConfigurationChanged(json);

        verify(parameterCache, never()).update(any(), any(), anyInt());
    }
}
