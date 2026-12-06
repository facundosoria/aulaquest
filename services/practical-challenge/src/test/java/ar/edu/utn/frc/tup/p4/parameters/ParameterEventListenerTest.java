package ar.edu.utn.frc.tup.p4.parameters;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParameterEventListenerTest {

    private static final String KEY = "t05.inline.max_written_answer";
    private static final UUID ORGANIZATION_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID ORGANIZATION_B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private final ParameterCache cache = new ParameterCache();
    private final ParameterEventListener listener = new ParameterEventListener(new ParameterEventHandler(cache));

    private int read(UUID organizationId) {
        return cache.getOrganizationInteger(organizationId, KEY, 50, 5000);
    }

    private void receive(String json) {
        listener.onEvent(new ConsumerRecord<>("administration.events", 0, 0L, "k", json));
    }

    private static String event(String type, String payload) {
        return event(type, null, payload);
    }

    private static String event(String type, UUID organizationId, String payload) {
        String organization = organizationId == null ? "null" : "\"" + organizationId + "\"";
        return "{\"event_id\":\"e1\",\"event_type\":\"" + type + "\",\"event_version\":1,"
                + "\"producer\":\"tema-12-backoffice-service\",\"organization_id\":" + organization
                + ",\"payload\":" + payload + "}";
    }

    @Test
    void tenantDefinitionValueIsStoredOnlyForItsOrganization() {
        receive(event("PARAMETER_DEFINITION_CREATED", ORGANIZATION_A,
                "{\"param_key\":\"" + KEY + "\",\"default_value\":700,\"version\":1}"));

        assertThat(read(ORGANIZATION_A)).isEqualTo(700);
        assertThatThrownBy(() -> read(ORGANIZATION_B)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void tenantConfigurationChangesOnlyTheNamedOrganization() {
        receive(event("PARAMETER_DEFINITION_CREATED",
                "{\"param_key\":\"" + KEY + "\",\"default_value\":700,\"version\":1}"));
        receive(event("GLOBAL_CONFIGURATION_CHANGED", ORGANIZATION_A,
                "{\"param_key\":\"" + KEY + "\",\"parameter_type\":\"SYSTEM\",\"value\":900,\"version\":2}"));

        assertThat(read(ORGANIZATION_A)).isEqualTo(900);
        assertThatThrownBy(() -> read(ORGANIZATION_B)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void globalConfigurationChangeInvalidatesPlatformDefaultWithoutChangingTenants() {
        receive(event("PARAMETER_DEFINITION_CREATED",
                "{\"param_key\":\"" + KEY + "\",\"default_value\":700,\"version\":1}"));
        receive(event("GLOBAL_CONFIGURATION_CHANGED", ORGANIZATION_A,
                "{\"param_key\":\"" + KEY + "\",\"value\":100,\"version\":2}"));
        receive(event("GLOBAL_CONFIGURATION_CHANGED",
                "{\"param_key\":\"" + KEY + "\",\"value\":800,\"version\":3}"));

        assertThat(read(ORGANIZATION_A)).isEqualTo(100);
        assertThatThrownBy(() -> cache.getPlatformInteger(KEY, 50, 5000))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> read(ORGANIZATION_B)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void otherEventTypesAndKeysAreIgnoredWithoutFailing() {
        assertThatCode(() -> {
            receive(event("PARAMETER_DEFINITION_UPDATED", ORGANIZATION_A,
                    "{\"param_key\":\"" + KEY + "\",\"value\":900,\"version\":5}"));
            receive(event("GLOBAL_CONFIGURATION_CHANGED", ORGANIZATION_A,
                    "{\"param_key\":\"PAR-12\",\"value\":3,\"version\":5}"));
            receive(event("GLOBAL_CONFIGURATION_CHANGED", ORGANIZATION_A,
                    "{\"param_key\":\"t10.unit.limit\",\"value\":3,\"version\":5}"));
            receive(event("GLOBAL_CONFIGURATION_CHANGED", ORGANIZATION_A, "{\"value\":3}"));
            receive(event("GLOBAL_CONFIGURATION_CHANGED", ORGANIZATION_A,
                    "{\"param_key\":\"" + KEY + "\",\"version\":9}"));
            receive("{\"event_type\":\"GLOBAL_CONFIGURATION_CHANGED\"}");
            receive("[]");
            listener.onEvent(new ConsumerRecord<>("administration.events", 0, 0L, "k", null));
        }).doesNotThrowAnyException();

        assertThatThrownBy(() -> read(ORGANIZATION_A)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void aMessageThatIsNotJsonIsRejectedSoItCanBeParked() {
        assertThatThrownBy(() -> receive("not json {"))
                .isInstanceOf(InvalidParameterEventException.class);
    }
}
