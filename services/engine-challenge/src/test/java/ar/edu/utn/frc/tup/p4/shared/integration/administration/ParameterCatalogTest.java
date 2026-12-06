package ar.edu.utn.frc.tup.p4.shared.integration.administration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventEnvelopes;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.DeclaredParameter;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.events.ParameterCatalogDeclaredPayload;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contract, snapshot, cache, and publication tests for the dynamic parameter catalog (issue #360).
 */
class ParameterCatalogTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-10-23T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    private final ParameterCatalog parameterCatalog = new ParameterCatalog();
    private final JsonMapper jsonMapper = JsonMapper.builder()
            .findAndAddModules()
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Test
    @DisplayName("catalogVersion_catalogChanged_versionMustIncrease")
    void catalogVersionCatalogChangedVersionMustIncrease() throws IOException {
        String snapshotJson = new ClassPathResource("parameter-catalog.snapshot.json")
                .getContentAsString(StandardCharsets.UTF_8);
        ParameterCatalogDeclaredPayload saved = jsonMapper.readValue(
                snapshotJson, ParameterCatalogDeclaredPayload.class);
        List<DeclaredParameter> current = parameterCatalog.toDeclaredParameters();

        assertThat(saved.ownerMicroservice()).isEqualTo(ParameterCatalog.OWNER_MICROSERVICE);
        if (current.equals(saved.parameters())) {
            assertThat(ParameterCatalog.CATALOG_VERSION).isEqualTo(saved.catalogVersion());
        } else {
            assertThat(ParameterCatalog.CATALOG_VERSION)
                    .as("El catálogo cambió: subí CATALOG_VERSION y actualizá parameter-catalog.snapshot.json")
                    .isGreaterThan(saved.catalogVersion());
        }
    }

    @Test
    void everyDeclaredParameterCompliesWithContractConstraints() {
        List<DeclaredParameter> parameters = parameterCatalog.toDeclaredParameters();

        assertThat(parameters).isNotEmpty().hasSizeLessThanOrEqualTo(100);
        assertThat(parameters).extracting(DeclaredParameter::paramKey).doesNotHaveDuplicates();

        Set<String> allowedValueTypes = Set.of("INTEGER", "DECIMAL", "BOOLEAN", "STRING", "OBJECT", "ARRAY");
        Set<String> allowedParameterTypes = Set.of("COURSE", "SYSTEM");
        Set<String> allowedReadiness = Set.of("READY", "PLANNED");

        for (DeclaredParameter param : parameters) {
            assertThat(param.paramKey())
                    .startsWith(ParameterCatalog.KEY_PREFIX)
                    .doesNotStartWith("PAR-")
                    .doesNotStartWith("SYS-")
                    .hasSizeLessThanOrEqualTo(50)
                    .matches("^[a-z0-9_.-]+$");
            assertThat(param.name()).isNotBlank().hasSizeLessThanOrEqualTo(100);
            if (param.description() != null) {
                assertThat(param.description()).hasSizeLessThanOrEqualTo(500);
            }
            assertThat(param.parameterType()).isIn(allowedParameterTypes);
            assertThat(param.valueType()).isIn(allowedValueTypes);
            assertThat(param.readiness()).isIn(allowedReadiness);
            if ("BOOLEAN".equals(param.valueType())) {
                assertThat(param.defaultValue()).isEqualTo(true);
                assertThat(param.validationRules()).isNull();
                continue;
            }
            assertThat(param.defaultValue()).isInstanceOf(Integer.class);
            int defaultVal = (Integer) param.defaultValue();
            int min = (Integer) param.validationRules().get("min");
            int max = (Integer) param.validationRules().get("max");
            assertThat(defaultVal).isBetween(min, max);
            assertThat(param.validationRules()).doesNotContainKey("rule");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesCatalogEventOnStartupWithT03ChallengesKeyAndSnakeCaseEnvelope() {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        ParameterCatalogPublisher publisher = new ParameterCatalogPublisher(
                parameterCatalog,
                kafka,
                jsonMapper,
                FIXED_CLOCK,
                "challenges.events",
                Event.DEFAULT_PRODUCER,
                true);

        publisher.publishOnStartup();
        publisher.publishPending();

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafka).send(
                eq("challenges.events"),
                eq(ParameterCatalog.OWNER_MICROSERVICE),
                payloadCaptor.capture());

        JsonNode envelope = jsonMapper.readTree(payloadCaptor.getValue());
        assertThat(envelope.get("event_id").asText()).isNotBlank();
        assertThat(envelope.get("event_type").asText()).isEqualTo(ChallengeEventTypes.PARAMETER_CATALOG_DECLARED);
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.get("timestamp").asText()).isEqualTo("2026-10-23T12:00:00Z");
        assertThat(envelope.get("producer").asText()).isEqualTo("tema-03-challenges-service");
        assertThat(envelope.path("organization_id").isNull() || envelope.path("organization_id").isMissingNode()).isTrue();

        JsonNode body = envelope.get("payload");
        assertThat(body.get("owner_microservice").asText()).isEqualTo("T03_CHALLENGES");
        assertThat(body.get("catalog_version").asInt()).isEqualTo(ParameterCatalog.CATALOG_VERSION);
        assertThat(body.get("parameters").isArray()).isTrue();
        assertThat(body.get("parameters")).hasSize(9);

        JsonNode first = body.get("parameters").get(0);
        assertThat(first.get("param_key").asText()).isEqualTo(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY);
        assertThat(first.get("parameter_type").asText()).isEqualTo("SYSTEM");
        assertThat(first.get("value_type").asText()).isEqualTo("INTEGER");
        assertThat(first.get("default_value").asInt()).isEqualTo(24);
        assertThat(first.get("readiness").asText()).isEqualTo("READY");
        assertThat(first.get("validation_rules").get("min").asInt()).isEqualTo(1);
        assertThat(first.get("validation_rules").get("max").asInt()).isEqualTo(720);
    }

    @Test
    @SuppressWarnings("unchecked")
    void doesNotBlockStartupWhenKafkaFailsAndSkipsWhenDisabled() {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        ParameterCatalogPublisher enabledPublisher = new ParameterCatalogPublisher(
                parameterCatalog, kafka, jsonMapper, FIXED_CLOCK,
                "challenges.events", Event.DEFAULT_PRODUCER, true);
        enabledPublisher.publishOnStartup();
        enabledPublisher.publishPending();
        verify(kafka).send(eq("challenges.events"), eq("T03_CHALLENGES"), anyString());

        KafkaTemplate<String, String> disabledKafka = mock(KafkaTemplate.class);
        ParameterCatalogPublisher disabledPublisher = new ParameterCatalogPublisher(
                parameterCatalog, disabledKafka, jsonMapper, FIXED_CLOCK,
                "challenges.events", Event.DEFAULT_PRODUCER, false);
        disabledPublisher.publishOnStartup();
        disabledPublisher.publishPending();
        verify(disabledKafka, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void retriesFailedCatalogAnnouncementWithStableIdentityAndStopsAfterSuccess() {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("offline")))
                .thenReturn(CompletableFuture.completedFuture(null));
        ParameterCatalogPublisher publisher = new ParameterCatalogPublisher(parameterCatalog, kafka, jsonMapper,
                FIXED_CLOCK, "challenges.events", Event.DEFAULT_PRODUCER, true);
        publisher.publishOnStartup();
        verify(kafka, never()).send(anyString(), anyString(), anyString());
        publisher.publishPending();
        publisher.publishPending();
        publisher.publishPending();
        ArgumentCaptor<String> payloads = ArgumentCaptor.forClass(String.class);
        verify(kafka, times(2)).send(anyString(), anyString(), payloads.capture());
        assertThat(payloads.getAllValues().get(0)).isEqualTo(payloads.getAllValues().get(1));
    }

    @Test
    void parameterCacheEnforcesMonotonicVersionAndFallsBackToFactoryDefaults() throws Exception {
        ObjectMapper jackson2 = new ObjectMapper();
        ParameterCache cache = new ParameterCache();
        String key = ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY;

        assertThat(cache.getBoundedInteger(key, 24, 1, 720)).isEqualTo(24);

        cache.update(key, jackson2.readTree("36"), 2);
        assertThat(cache.getBoundedInteger(key, 24, 1, 720)).isEqualTo(36);

        // Older or equal version is ignored
        cache.update(key, jackson2.readTree("12"), 2);
        cache.update(key, jackson2.readTree("10"), 1);
        assertThat(cache.getBoundedInteger(key, 24, 1, 720)).isEqualTo(36);

        // Out-of-range or wrong-type value falls back to factory default
        cache.update(key, jackson2.readTree("9999"), 3);
        assertThat(cache.getBoundedInteger(key, 24, 1, 720)).isEqualTo(24);

        cache.update(key, jackson2.readTree("\"not-an-int\""), 4);
        assertThat(cache.getBoundedInteger(key, 24, 1, 720)).isEqualTo(24);
    }

    @Test
    void parameterCacheKeepsOrganizationOverridesSeparateFromPlatformDefaults() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ParameterCache cache = new ParameterCache();
        String key = ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY;
        UUID firstOrganization = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID secondOrganization = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

        cache.update(null, key, mapper.readTree("30"), 1);
        cache.update(firstOrganization, key, mapper.readTree("42"), 1);

        assertThat(cache.getBoundedInteger(firstOrganization, key, 24, 1, 720)).isEqualTo(42);
        assertThat(cache.getBoundedInteger(secondOrganization, key, 24, 1, 720)).isEqualTo(30);
        assertThat(cache.getBoundedInteger(key, 24, 1, 720)).isEqualTo(30);

        cache.update(firstOrganization, key, mapper.readTree("36"), 1);
        assertThat(cache.getBoundedInteger(firstOrganization, key, 24, 1, 720)).isEqualTo(42);
        assertThat(cache.versionOf(firstOrganization, key)).isEqualTo(1);
    }

    @Test
    void invalidOrganizationOverridesFallBackToTheEffectivePlatformValue() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ParameterCache cache = new ParameterCache();
        String key = ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY;
        UUID organization = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        cache.update(key, mapper.readTree("48"), 1);

        cache.update(organization, key, mapper.readTree("0"), 1);
        assertThat(cache.getBoundedInteger(organization, key, 24, 1, 720)).isEqualTo(48);

        cache.update(organization, key, mapper.readTree("\"not-an-int\""), 2);
        assertThat(cache.getInteger(organization, key, 24)).isEqualTo(48);
        assertThat(cache.getBoundedInteger(organization, key, 24, 1, 720)).isEqualTo(48);

        cache.update(organization, key, mapper.readTree("1000"), 3);
        assertThat(cache.getBoundedInteger(organization, key, 24, 1, 720)).isEqualTo(48);

        cache.update(key, mapper.readTree("9999"), 2);
        assertThat(cache.getBoundedInteger(organization, key, 24, 1, 720)).isEqualTo(24);
    }

    @Test
    void challengeEventListenerSilentlyIgnoresParameterCatalogDeclaredOnSharedTopic() {
        ParameterCatalogPublisher publisher = new ParameterCatalogPublisher(
                parameterCatalog, null, jsonMapper, FIXED_CLOCK,
                "challenges.events", Event.DEFAULT_PRODUCER, true);
        String catalogJson = jsonMapper.writeValueAsString(publisher.buildEvent());

        ContentConfirmation content = mock(ContentConfirmation.class);
        ChallengeLifecycle lifecycle = mock(ChallengeLifecycle.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        PracticalAttemptFactReader practical = mock(PracticalAttemptFactReader.class);
        TheoreticalAttemptFactReader theoretical = mock(TheoreticalAttemptFactReader.class);
        ChallengeEventListener listener = new ChallengeEventListener(
                new ChallengeEventEnvelopes(jsonMapper, List.of("practical-service"), List.of("theoretical-service"),
                        mock(EventOrganizationGuard.class)),
                content, lifecycle, transitions, practical, theoretical, new SimpleMeterRegistry());

        listener.onMessage(catalogJson);

        verifyNoInteractions(content, lifecycle, transitions, practical, theoretical);
    }

    @Test
    void skipsPublicationWithoutKafkaTemplate() {
        ParameterCatalogPublisher withoutKafka = new ParameterCatalogPublisher(
                parameterCatalog, null, jsonMapper, FIXED_CLOCK,
                "challenges.events", Event.DEFAULT_PRODUCER, true);

        assertThatNoException().isThrownBy(withoutKafka::publishCatalog);
    }

    @Test
    @SuppressWarnings("unchecked")
    void doesNotPropagateSynchronousSendFailure() {
        KafkaTemplate<String, String> failingKafka = mock(KafkaTemplate.class);
        when(failingKafka.send(anyString(), anyString(), anyString()))
                .thenThrow(new IllegalStateException("sync producer failure"));
        ParameterCatalogPublisher syncFailPublisher = new ParameterCatalogPublisher(
                parameterCatalog, failingKafka, jsonMapper, FIXED_CLOCK,
                "challenges.events", Event.DEFAULT_PRODUCER, true);

        assertThatNoException().isThrownBy(syncFailPublisher::publishCatalog);

        verify(failingKafka).send(eq("challenges.events"), eq(ParameterCatalog.OWNER_MICROSERVICE), anyString());
    }
}
