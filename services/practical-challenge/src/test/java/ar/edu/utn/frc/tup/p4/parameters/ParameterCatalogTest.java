package ar.edu.utn.frc.tup.p4.parameters;

import ar.edu.utn.frc.tup.p4.events.kafka.DeclaredParameter;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParameterCatalogTest {

    private static final Pattern KEY_FORMAT = Pattern.compile("^[a-zA-Z0-9_.-]+$");
    private static final Set<String> VALUE_TYPES =
            Set.of("INTEGER", "DECIMAL", "BOOLEAN", "STRING", "OBJECT", "ARRAY");

    private final List<DeclaredParameter> parameters = new ParameterCatalog().toDeclaredParameters();

    @Test
    void everyKeyStartsWithT05AndRespectsTheKeyRules() {
        for (DeclaredParameter parameter : parameters) {
            assertThat(parameter.paramKey()).startsWith("t05.").matches(KEY_FORMAT).hasSizeLessThanOrEqualTo(50)
                    .doesNotStartWith("PAR-").doesNotStartWith("SYS-");
        }
    }

    @Test
    void keysAreUnique() {
        assertThat(parameters.stream().map(DeclaredParameter::paramKey).collect(Collectors.toSet()))
                .hasSameSizeAs(parameters);
    }

    @Test
    void textsAreWithinTheContractLimits() {
        for (DeclaredParameter parameter : parameters) {
            assertThat(parameter.name()).isNotBlank().hasSizeLessThanOrEqualTo(100);
            assertThat(parameter.description()).hasSizeLessThanOrEqualTo(500);
        }
    }

    @Test
    void typesAndReadinessUseTheAllowedValues() {
        for (DeclaredParameter parameter : parameters) {
            assertThat(parameter.parameterType()).isIn("COURSE", "SYSTEM");
            assertThat(parameter.scope()).isEqualTo("ORGANIZATION");
            assertThat(parameter.valueType()).isIn(VALUE_TYPES);
            assertThat(parameter.readiness()).isIn("READY", "PLANNED");
        }
    }

    @Test
    void capabilityValuesRespectTheirRulesButAreNotRuntimeFallbacks() {
        for (DeclaredParameter parameter : parameters) {
            Map<String, Object> rules = parameter.validationRules();
            int value = (Integer) parameter.defaultValue();

            assertThat(rules).containsOnlyKeys("min", "max");
            assertThat(value).isBetween((Integer) rules.get("min"), (Integer) rules.get("max"));
            assertThat((Integer) rules.get("min")).isLessThan((Integer) rules.get("max"));
        }
    }

    @Test
    void organizationParameterHasNoFactoryValueWhenNoEventHasArrived() {
        DeclaredParameter written = parameters.stream()
                .filter(p -> p.paramKey().equals(ParameterCatalog.MAX_WRITTEN_ANSWER_KEY)).findFirst().orElseThrow();

        assertThat(written.defaultValue()).isEqualTo(ParameterCatalog.MAX_WRITTEN_ANSWER_DEFAULT);
        assertThat(written.readiness()).isEqualTo("READY");
        assertThatThrownBy(() -> new ParameterCache()
                .getOrganizationInteger(UUID.randomUUID(), written.paramKey(), ParameterCatalog.MAX_WRITTEN_ANSWER_MIN,
                        ParameterCatalog.MAX_WRITTEN_ANSWER_MAX))
                .isInstanceOf(ResponseStatusException.class);
    }
}
