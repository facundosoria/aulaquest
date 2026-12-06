package ar.edu.utn.frc.tup.p4.shared.integration.administration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Tests for Backoffice dynamic parameter event filtering and idempotency. */
class AdministrationParametersEventConsumerTest {

    private final ParameterCache parameterCache = new ParameterCache();

    @Test
    void shouldIgnoreRepeatedEventsForTheDynamicCache() {
        AdministrationParametersEventConsumer consumer = consumer();
        String event = """
                {"event_id":"event-1","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"tema-12-backoffice-service",
                 "payload":{"param_key":"t03.correction.practical_deadline_hours",
                            "old_value":24,"new_value":30,"version":2,
                            "changed_by":"admin","changed_at":"2026-10-13T17:00:00Z"}}
                """;

        consumer.onConfigurationChanged(event);
        consumer.onConfigurationChanged(event);

        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24))
                .isEqualTo(30);
    }

    @Test
    void shouldReadTheLegacyKeyNameForCompatibility() {
        AdministrationParametersEventConsumer consumer = consumer();
        String event = """
                {"event_id":"event-legacy","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"tema-12-backoffice-service",
                 "payload":{"key":"t03.correction.practical_deadline_hours","version":4,"value":48}}
                """;

        consumer.onConfigurationChanged(event);

        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24))
                .isEqualTo(48);
    }

    @Test
    void shouldIgnoreAnEventWithoutParameterIdentifier() {
        AdministrationParametersEventConsumer consumer = consumer();

        consumer.onConfigurationChanged(
                "{\"event_id\":\"event-4\",\"event_type\":\"GLOBAL_CONFIGURATION_CHANGED\",\"event_version\":1,"
                        + "\"producer\":\"tema-12-backoffice-service\","
                        + "\"payload\":{\"new_value\":\"4\",\"changed_at\":\"2026-10-13T17:00:00Z\"}}");

        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24))
                .isEqualTo(24);
    }

    @Test
    void shouldIgnoreOtherTypesAndMalformedMessages() {
        AdministrationParametersEventConsumer consumer = consumer();

        consumer.onConfigurationChanged(
                "{\"event_id\":\"event-2\",\"event_type\":\"OTHER\",\"event_version\":1,\"payload\":{}}");
        consumer.onConfigurationChanged(
                "{\"eventId\":\"event-3\",\"eventType\":\"GLOBAL_CONFIGURATION_CHANGED\","
                        + "\"eventVersion\":1,\"payload\":{\"param_key\":\"t03.correction.practical_deadline_hours\","
                        + "\"value\":99,\"version\":2}}");
        consumer.onConfigurationChanged("not-json");

        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24))
                .isEqualTo(24);
    }

    @Test
    void shouldIgnoreConfigurationEventsFromAnotherProducer() {
        AdministrationParametersEventConsumer consumer = consumer();

        consumer.onConfigurationChanged("""
                {"event_id":"foreign-event","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"unknown-service","payload":{"param_key":"t03.correction.practical_deadline_hours",
                                                        "value":99,"version":2}}
                """);

        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24))
                .isEqualTo(24);
    }

    @Test
    void shouldIgnoreNonIntegerEventVersions() {
        AdministrationParametersEventConsumer consumer = consumer();

        consumer.onConfigurationChanged("""
                {"event_id":"string-version","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":"1",
                 "producer":"tema-12-backoffice-service","payload":{"param_key":"t03.correction.practical_deadline_hours",
                                                                  "value":99,"version":2}}
                """);
        consumer.onConfigurationChanged("""
                {"event_id":"fraction-version","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1.5,
                 "producer":"tema-12-backoffice-service","payload":{"param_key":"t03.correction.practical_deadline_hours",
                                                                  "value":99,"version":2}}
                """);

        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24))
                .isEqualTo(24);
    }

    @Test
    void shouldUpdateDynamicParameterCacheOnDefinitionCreatedAndGlobalConfigurationChanged() {
        AdministrationParametersEventConsumer consumer = consumer();
        String definitionCreated = """
                {"event_id":"event-def-1","event_type":"PARAMETER_DEFINITION_CREATED","event_version":1,
                 "producer":"tema-12-backoffice-service",
                 "payload":{"param_key":"t03.correction.practical_deadline_hours",
                            "owner_microservice":"T03_CHALLENGES","parameter_type":"SYSTEM",
                            "value_type":"INTEGER","default_value":30,"version":1}}
                """;
        String valueChanged = """
                {"event_id":"event-chg-2","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"tema-12-backoffice-service",
                 "payload":{"param_key":"t03.correction.practical_deadline_hours",
                            "parameter_type":"SYSTEM","value":48,"version":2}}
                """;
        String staleVersion = """
                {"event_id":"event-chg-1","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"tema-12-backoffice-service",
                 "payload":{"param_key":"t03.correction.practical_deadline_hours",
                            "parameter_type":"SYSTEM","value":12,"version":1}}
                """;
        String unknownForeignKey = """
                {"event_id":"event-foreign-key","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"tema-12-backoffice-service",
                 "payload":{"param_key":"t10.unit.characters_limit",
                            "parameter_type":"COURSE","value":250,"version":1}}
                """;
        String unversionedValue = """
                {"event_id":"event-no-version","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"tema-12-backoffice-service",
                 "payload":{"param_key":"t03.correction.theoretical_deadline_hours",
                            "parameter_type":"SYSTEM","value":96}}
                """;

        consumer.onConfigurationChanged(definitionCreated);
        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24))
                .isEqualTo(30);

        consumer.onConfigurationChanged(valueChanged);
        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24))
                .isEqualTo(48);

        consumer.onConfigurationChanged(staleVersion);
        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24))
                .isEqualTo(48);

        consumer.onConfigurationChanged(unknownForeignKey);
        assertThat(parameterCache.getInteger("t10.unit.characters_limit", 100))
                .isEqualTo(250);

        consumer.onConfigurationChanged(unversionedValue);
        assertThat(parameterCache.getInteger(ParameterCatalog.THEORETICAL_DEADLINE_HOURS_KEY, 72))
                .isEqualTo(72);
    }

    @Test
    void shouldApplyOrganizationConfigurationWithoutChangingOtherOrganizationsOrPlatformDefault() {
        UUID organizationId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID otherOrganizationId = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        AdministrationParametersEventConsumer consumer = consumer();
        String event = """
                {"event_id":"tenant-change","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"tema-12-backoffice-service",
                 "organization_id":"%s",
                 "payload":{"param_key":"t03.correction.practical_deadline_hours",
                            "value":48,"version":2}}
                """.formatted(organizationId);

        consumer.onConfigurationChanged(event);

        assertThat(parameterCache.getInteger(organizationId,
                ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24)).isEqualTo(48);
        assertThat(parameterCache.getInteger(otherOrganizationId,
                ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24)).isEqualTo(24);
        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24)).isEqualTo(24);
    }

    @ParameterizedTest
    @ValueSource(strings = {"123", "\"not-a-uuid\"", "\"AAAAAAAA-AAAA-AAAA-AAAA-AAAAAAAAAAAA\""})
    void shouldIgnoreAnEventWithMalformedOrganization(String organizationJson) {
        AdministrationParametersEventConsumer consumer = consumer();

        consumer.onConfigurationChanged("""
                {"event_id":"bad-organization","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"tema-12-backoffice-service","organization_id":%s,
                 "payload":{"param_key":"t03.correction.practical_deadline_hours","value":50,"version":2}}
                """.formatted(organizationJson));

        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24)).isEqualTo(24);
    }

    @Test
    void shouldIgnoreAnEventWithoutValue() {
        AdministrationParametersEventConsumer consumer = consumer();

        consumer.onConfigurationChanged("""
                {"event_id":"no-value","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"tema-12-backoffice-service",
                 "payload":{"param_key":"t03.correction.practical_deadline_hours","version":2}}
                """);

        assertThat(parameterCache.getInteger(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, 24)).isEqualTo(24);
    }

    @Test
    void shouldAcceptAValidEventWithoutAnInjectedCache() {
        String event = """
                {"event_id":"no-injected-cache","event_type":"GLOBAL_CONFIGURATION_CHANGED","event_version":1,
                 "producer":"tema-12-backoffice-service",
                 "payload":{"param_key":"t03.correction.practical_deadline_hours","value":36,"version":2}}
                """;
        AdministrationParametersEventConsumer internalCache = new AdministrationParametersEventConsumer(
                new ObjectMapper());
        AdministrationParametersEventConsumer nullCache = new AdministrationParametersEventConsumer(
                new ObjectMapper(), null);

        assertThatNoException().isThrownBy(() -> internalCache.onConfigurationChanged(event));
        assertThatNoException().isThrownBy(() -> nullCache.onConfigurationChanged(event));
    }

    private AdministrationParametersEventConsumer consumer() {
        return new AdministrationParametersEventConsumer(new ObjectMapper(), parameterCache);
    }
}
