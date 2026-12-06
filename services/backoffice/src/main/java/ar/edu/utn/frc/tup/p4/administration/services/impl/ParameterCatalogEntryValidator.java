package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Applies catalog contract and value rules to declared parameter entries. */
@Component
@RequiredArgsConstructor
public class ParameterCatalogEntryValidator {
    /** Maximum parameter key length accepted by the catalog contract. */
    private static final int MAX_KEY_LENGTH = 50;
    /** Maximum parameter name length accepted by the catalog contract. */
    private static final int MAX_NAME_LENGTH = 100;
    /** Maximum parameter description length accepted by the catalog contract. */
    private static final int MAX_DESCRIPTION_LENGTH = 500;
    /** Producers recognized by the catalog contract. */
    private static final Set<String> OWNERS = Set.of("T01_USERS", "T02_COURSES", "T03_CHALLENGES",
            "T05_PRACTICES", "T07_LLM", "T08_ACCOUNTING", "T09_MARKET", "T10_ROADMAP", "T12_BACKOFFICE");
    /** Value types accepted by parameter definitions. */
    private static final Set<String> VALUE_TYPES = Set.of("INTEGER", "DECIMAL", "BOOLEAN", "STRING", "OBJECT", "ARRAY");
    /** Key prefixes reserved for each producer. */
    private static final Map<String, String> PREFIXES = Map.of("T01_USERS", "t01.", "T02_COURSES", "t02.",
            "T03_CHALLENGES", "t03.", "T05_PRACTICES", "t05.", "T07_LLM", "t07.",
            "T08_ACCOUNTING", "t08.", "T09_MARKET", "t09.", "T10_ROADMAP", "t10.");
    /**
     * Domain topic of each producer (contratos-kafka v11: one topic per
     * domain). T03 and T05 share {@code challenges.events}.
     */
    private static final Map<String, String> OWNER_TOPICS = Map.of("T01_USERS", "users.events",
            "T02_COURSES", "courses.events", "T03_CHALLENGES", "challenges.events",
            "T05_PRACTICES", "challenges.events", "T07_LLM", "llm.events", "T08_ACCOUNTING", "accounting.events",
            "T09_MARKET", "market.events", "T10_ROADMAP", "roadmap.events");
    /** Validation rule names allowed for each value type. */
    private static final Map<String, Set<String>> RULES = Map.of(
            "INTEGER", Set.of("min", "max"), "DECIMAL", Set.of("min", "max"),
            "STRING", Set.of("min_length", "max_length", "pattern", "allow_blank"),
            "ARRAY", Set.of("min_items", "max_items"),
            "OBJECT", Set.of("required_keys", "min_properties", "max_properties", "value_min", "value_max"),
            "BOOLEAN", Set.of());
    /** Parameter value validator used for default values. */
    private final ParameterValidationService validationService;

    /** Checks that an owner belongs to the known catalog producer set.
     *
     * @param owner catalog producer owner
     * @return true when the owner is recognized
     */
    public boolean isOwnerAllowed(String owner) {
        return OWNERS.contains(owner);
    }

    /**
     * Checks that a catalog was read from the domain topic of the owner that
     * declares it.
     *
     * @param owner catalog producer owner
     * @param topic topic the record was consumed from
     * @return true when the topic is the domain topic of that owner
     */
    public boolean isTopicOfOwner(String owner, String topic) {
        return topic != null && topic.equals(OWNER_TOPICS.get(owner));
    }

    /** Validates one entry and returns its stable rejection code when invalid.
     *
     * @param owner catalog owner identifier
     * @param entry parameter declaration to validate
     * @param seen keys already processed from this catalog
     * @return rejection code or null when valid
     */
    public String validate(String owner, ParameterCatalogEventDto.Entry entry, Set<String> seen) {
        String key = entry.getParamKey();
        String keyError = validateKey(owner, key, seen);
        if (keyError != null) {
            return keyError;
        }
        String metadataError = validateMetadata(entry);
        if (metadataError != null) {
            return metadataError;
        }
        String rulesError = validateRules(entry);
        if (rulesError != null) {
            return rulesError;
        }
        ParameterDefinition definition = ParameterDefinition.builder().paramKey(key).valueType(entry.getValueType())
                .validationRules(entry.getValidationRules()).build();
        ValidationResult result = validationService.validate(definition, entry.getDefaultValue());
        return result.isValid() ? null : "DEFAULT_VIOLATES_RULES";
    }

    private String validateKey(String owner, String key, Set<String> seen) {
        if (key == null || key.length() > MAX_KEY_LENGTH || !key.matches("^[a-zA-Z0-9_.-]+$")) {
            return "INVALID_KEY";
        }
        if (key.startsWith("PAR-") || key.startsWith("SYS-")) {
            return "RESERVED_PREFIX";
        }
        String prefix = PREFIXES.get(owner);
        if (prefix != null && !key.startsWith(prefix)) {
            return "KEY_PREFIX_MISMATCH";
        }
        if (!seen.add(key)) {
            return "DUPLICATE_KEY";
        }
        return null;
    }

    private String validateMetadata(ParameterCatalogEventDto.Entry entry) {
        if (!VALUE_TYPES.contains(entry.getValueType())) {
            return "INVALID_VALUE_TYPE";
        }
        if (!"COURSE".equals(entry.getParameterType()) && !"SYSTEM".equals(entry.getParameterType())) {
            return "INVALID_PARAMETER_TYPE";
        }
        if (entry.getScope() != null && !"PLATFORM".equals(entry.getScope())
                && !"ORGANIZATION".equals(entry.getScope())) {
            return "INVALID_SCOPE";
        }
        if (entry.getName() == null || entry.getName().isBlank() || entry.getName().length() > MAX_NAME_LENGTH
                || entry.getDescription() != null && entry.getDescription().length() > MAX_DESCRIPTION_LENGTH) {
            return "FIELD_TOO_LONG";
        }
        if (!"READY".equals(entry.getReadiness()) && !"PLANNED".equals(entry.getReadiness())) {
            return "INVALID_PARAMETER_TYPE";
        }
        return null;
    }

    private String validateRules(ParameterCatalogEventDto.Entry entry) {
        if (entry.getValidationRules() instanceof Map<?, ?> rules
                && !RULES.get(entry.getValueType()).containsAll(rules.keySet())) {
            return "RULE_NOT_ALLOWED";
        }
        if (entry.getValidationRules() != null && !(entry.getValidationRules() instanceof Map<?, ?>)) {
            return "RULE_NOT_ALLOWED";
        }
        return null;
    }
}
