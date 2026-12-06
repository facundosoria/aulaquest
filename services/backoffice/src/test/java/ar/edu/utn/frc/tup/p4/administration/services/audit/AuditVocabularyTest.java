package ar.edu.utn.frc.tup.p4.administration.services.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Protects the public audit vocabulary, including phase-one constants. */
@Tag("unit")
@DisplayName("Audit vocabulary")
class AuditVocabularyTest {

    /** Verifies vocabulary naming, uniqueness and separation.
     * @throws IllegalAccessException if public vocabulary is inaccessible
     */
    @Test
    @DisplayName("Actions and entity types are unique and disjoint uppercase names")
    void vocabulary_allConstants_areUniqueDisjointScreamingSnake() throws IllegalAccessException {
        // GIVEN / WHEN
        Set<String> actions = values(AuditActions.class);
        Set<String> entities = values(AuditEntityTypes.class);
        Set<String> overlap = new HashSet<>(actions);
        overlap.retainAll(entities);
        // THEN
        assertTrue(overlap.isEmpty(), "Actions must not reuse entity type names");
    }

    /** Verifies all phase-one and requested phase-two actions remain available.
     * @throws IllegalAccessException if public vocabulary is inaccessible
     */
    @Test
    @DisplayName("The vocabulary includes every phase-one and phase-two action")
    void actions_requiredNames_arePresent() throws IllegalAccessException {
        // GIVEN
        List<String> expected = List.of("PARAMETER_CHANGED", "PARAMETER_DEFINITION_CREATED",
                "PARAMETER_DELETED", "SYSTEM_SETTING_CHANGED", "LLM_MODEL_CREATED",
                "LLM_MODEL_ACTIVATED", "LLM_MODEL_DELETED", "LLM_CREDENTIAL_CREATED",
                "LLM_CREDENTIAL_DELETED", "ALERT_THRESHOLD_CREATED", "ALERT_THRESHOLD_UPDATED",
                "ALERT_THRESHOLD_DELETED", "REPORT_EXPORTED", "GIT_INTEGRATION_CHANGED",
                "ALERT_RESOLVED", "ALERT_DELETED", "MANUAL_ALERT_CREATED", "MANUAL_ALERT_DELETED");
        // WHEN
        Set<String> actual = values(AuditActions.class);
        // THEN
        assertTrue(actual.containsAll(expected));
    }

    /** Verifies required entity types without forbidding later course types.
     * @throws IllegalAccessException if public vocabulary is inaccessible
     */
    @Test
    @DisplayName("The vocabulary includes every phase-one and phase-two entity")
    void entityTypes_requiredNames_arePresent() throws IllegalAccessException {
        // GIVEN
        List<String> expected = List.of("GLOBAL_PARAMETER", "PARAMETER_DEFINITION", "SYSTEM_SETTING",
                "LLM_MODEL", "LLM_CREDENTIAL", "ALERT_THRESHOLD", "REPORT_EXPORT",
                "GIT_INTEGRATION", "ALERT", "MANUAL_ALERT");
        // WHEN
        Set<String> actual = values(AuditEntityTypes.class);
        // THEN
        assertTrue(actual.containsAll(expected));
    }

    /** Reads and validates each public string constant.
     * @param vocabulary constants class
     * @return unique constant values
     * @throws IllegalAccessException if a constant is inaccessible
     */
    private Set<String> values(Class<?> vocabulary) throws IllegalAccessException {
        Set<String> result = new HashSet<>();
        for (Field field : vocabulary.getFields()) {
            assertEquals(String.class, field.getType());
            assertTrue(Modifier.isStatic(field.getModifiers()));
            assertTrue(Modifier.isFinal(field.getModifiers()));
            String value = (String) field.get(null);
            assertTrue(value.matches("[A-Z][A-Z0-9]*(_[A-Z0-9]+)*"));
            assertEquals(field.getName(), value);
            assertTrue(result.add(value), "Duplicate audit constant: " + value);
        }
        assertTrue(!result.isEmpty(), "Vocabulary must not be empty");
        return result;
    }
}
