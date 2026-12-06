package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.dtos.events.DeclaredParameterDto;
import ar.edu.utn.frc.tup.p4.dtos.events.ParameterCatalogDeclaredPayloadDto;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link ParameterCatalog} (tpi-market#273, sections 3, 4.2
 * and 7): the declared entries follow Backoffice's rules, and a change to the
 * list cannot ship without raising {@link ParameterCatalog#CATALOG_VERSION}.
 */
@DisplayName("ParameterCatalog: Backoffice rules and the version guard")
class ParameterCatalogTest {

    private static final String SNAPSHOT = "/parameter-catalog.snapshot.json";
    private static final Pattern KEY_FORMAT = Pattern.compile("^[a-zA-Z0-9_.-]+$");
    private static final int MAX_KEY_LENGTH = 50;
    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_DESCRIPTION_LENGTH = 500;
    private static final int MAX_ENTRIES = 100;
    private static final Set<String> PARAMETER_TYPES = Set.of("COURSE", "SYSTEM");
    private static final Set<String> VALUE_TYPES = Set.of("INTEGER", "DECIMAL", "BOOLEAN", "STRING", "OBJECT", "ARRAY");
    private static final Set<String> READINESS = Set.of("READY", "PLANNED");
    private static final Map<String, Set<String>> ALLOWED_RULES = Map.of(
            "INTEGER", Set.of("min", "max"),
            "DECIMAL", Set.of("min", "max"),
            "STRING", Set.of("min_length", "max_length", "pattern", "allow_blank"),
            "ARRAY", Set.of("min_items", "max_items"),
            "OBJECT", Set.of("required_keys", "min_properties", "max_properties", "value_min", "value_max"),
            "BOOLEAN", Set.of());

    private final ParameterCatalog parameterCatalog = new ParameterCatalog();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("catalogVersion_catalogChanged_versionMustIncrease")
    void catalogVersion_catalogChanged_versionMustIncrease() throws IOException {
        JsonNode saved = readSnapshot();
        JsonNode current = objectMapper.valueToTree(parameterCatalog.declaredParameters());
        int savedVersion = saved.path("catalog_version").asInt();

        if (current.equals(saved.path("parameters"))) {
            assertThat(ParameterCatalog.CATALOG_VERSION)
                    .as("The catalog did not change: CATALOG_VERSION must match the snapshot")
                    .isEqualTo(savedVersion);
        } else {
            assertThat(ParameterCatalog.CATALOG_VERSION)
                    .as("El catálogo cambió: subí CATALOG_VERSION y actualizá el snapshot.")
                    .isGreaterThan(savedVersion);
        }
    }

    @Test
    @DisplayName("snapshot: owner T09_MARKET, the current version and the declared list")
    void snapshot_carriesOwnerVersionAndList() {
        ParameterCatalogDeclaredPayloadDto snapshot = parameterCatalog.snapshot();

        assertThat(snapshot.ownerMicroservice()).isEqualTo("T09_MARKET");
        assertThat(snapshot.catalogVersion()).isEqualTo(ParameterCatalog.CATALOG_VERSION).isPositive();
        assertThat(snapshot.parameters()).isEqualTo(parameterCatalog.declaredParameters());
    }

    @Test
    @DisplayName("entries: key format, t09. prefix, no reserved prefix, no duplicates and at most 100 entries")
    void entries_keysFollowBackofficeRules() {
        List<DeclaredParameterDto> parameters = parameterCatalog.declaredParameters();
        Set<String> seen = new HashSet<>();
        List<String> violations = new ArrayList<>();

        assertThat(parameters).hasSizeLessThanOrEqualTo(MAX_ENTRIES);
        for (DeclaredParameterDto parameter : parameters) {
            String key = parameter.paramKey();
            if (key == null || !KEY_FORMAT.matcher(key).matches() || key.length() > MAX_KEY_LENGTH) {
                violations.add(key + ": INVALID_KEY");
                continue;
            }
            if (key.startsWith("PAR-") || key.startsWith("SYS-")) {
                violations.add(key + ": RESERVED_PREFIX");
            }
            if (!key.startsWith(ParameterCatalog.KEY_PREFIX)) {
                violations.add(key + ": KEY_PREFIX_MISMATCH");
            }
            if (!seen.add(key)) {
                violations.add(key + ": DUPLICATE_KEY");
            }
        }

        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("entries: types, texts, rules and default value are the ones Backoffice accepts")
    void entries_fieldsFollowBackofficeRules() {
        List<String> violations = new ArrayList<>();

        for (DeclaredParameterDto parameter : parameterCatalog.declaredParameters()) {
            String key = parameter.paramKey();
            if (!PARAMETER_TYPES.contains(parameter.parameterType())) {
                violations.add(key + ": INVALID_PARAMETER_TYPE");
            }
            if (!VALUE_TYPES.contains(parameter.valueType())) {
                violations.add(key + ": INVALID_VALUE_TYPE");
                continue;
            }
            if (!READINESS.contains(parameter.readiness())) {
                violations.add(key + ": invalid readiness");
            }
            if (parameter.name() == null || parameter.name().isBlank()
                    || parameter.name().length() > MAX_NAME_LENGTH
                    || parameter.description() != null && parameter.description().length() > MAX_DESCRIPTION_LENGTH) {
                violations.add(key + ": FIELD_TOO_LONG");
            }
            Map<String, Object> rules = parameter.validationRules() == null ? Map.of() : parameter.validationRules();
            if (!ALLOWED_RULES.get(parameter.valueType()).containsAll(rules.keySet())) {
                violations.add(key + ": RULE_NOT_ALLOWED");
            }
            if (!defaultRespectsRules(parameter.valueType(), parameter.defaultValue(), rules)) {
                violations.add(key + ": DEFAULT_VIOLATES_RULES");
            }
        }

        assertThat(violations).isEmpty();
    }

    private static boolean defaultRespectsRules(String valueType, Object defaultValue, Map<String, Object> rules) {
        if (defaultValue == null) {
            return false;
        }
        if (!"INTEGER".equals(valueType) && !"DECIMAL".equals(valueType)) {
            return true;
        }
        if (!(defaultValue instanceof Number number)) {
            return false;
        }
        double value = number.doubleValue();
        boolean aboveMin = !(rules.get("min") instanceof Number min) || value >= min.doubleValue();
        boolean belowMax = !(rules.get("max") instanceof Number max) || value <= max.doubleValue();
        return aboveMin && belowMax && ("DECIMAL".equals(valueType) || value == Math.rint(value));
    }

    private JsonNode readSnapshot() throws IOException {
        try (InputStream input = ParameterCatalogTest.class.getResourceAsStream(SNAPSHOT)) {
            assertThat(input).as("snapshot " + SNAPSHOT + " must exist").isNotNull();
            return objectMapper.readTree(input);
        }
    }
}
