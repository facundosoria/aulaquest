package ar.edu.utn.frc.tup.p4.services.courseCohort;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CohortSettingsValidatorTest {

    @Test
    void validateDocumentRefusesAChangeThatGrowsTheDocumentPastTheKeyLimit() {
        Map<String, Object> settings = settingsWithKeys(CohortSettingsValidator.MAX_KEYS + 1);

        ResponseStatusException refused = assertThrows(ResponseStatusException.class,
                () -> CohortSettingsValidator.validateDocument(settings, Set.of("key0"),
                        CohortSettingsValidator.MAX_KEYS));
        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatusCode());
    }

    @Test
    void validateDocumentLetsALegacyDocumentOverTheLimitEditItsKeys() {
        Map<String, Object> settings = settingsWithKeys(CohortSettingsValidator.MAX_KEYS + 5);

        CohortSettingsValidator.validateDocument(settings, Set.of("key0"), CohortSettingsValidator.MAX_KEYS + 5);
    }

    private static Map<String, Object> settingsWithKeys(int count) {
        Map<String, Object> settings = new HashMap<>();
        for (int i = 0; i < count; i++) {
            settings.put("key" + i, "value");
        }
        return settings;
    }

    @Test
    void normalizeTrimsStringValues() {
        Object result = CohortSettingsValidator.normalize(CohortSettingsValidator.DISPLAY_NAME_KEY, "  Cohort A  ");
        assertThat(result).isEqualTo("Cohort A");
    }

    @Test
    void normalizeDisplayNameValidatesLength() {
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.DISPLAY_NAME_KEY, "Valid Name"))
                .isEqualTo("Valid Name");

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.DISPLAY_NAME_KEY, "A".repeat(101)));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.DISPLAY_NAME_KEY, 123));
    }

    @Test
    void normalizeBiomesAcceptsKnownDistinctNonEmptyLists() {
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.BIOMES_KEY,
                List.of("MEADOW", "PIRATE_ISLAND"))).isEqualTo(List.of("MEADOW", "PIRATE_ISLAND"));

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.BIOMES_KEY, List.of()));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.BIOMES_KEY, List.of("ATLANTIS")));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.BIOMES_KEY, List.of("SNOW", "SNOW")));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.BIOMES_KEY, "MEADOW"));
    }

    @Test
    void normalizeDescriptionValidatesLength() {
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.DESCRIPTION_KEY, "Some desc"))
                .isEqualTo("Some desc");

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.DESCRIPTION_KEY, "A".repeat(501)));
    }

    @Test
    void normalizeShortDescriptionValidatesLength() {
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.SHORT_DESCRIPTION_KEY, "Short desc"))
                .isEqualTo("Short desc");

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.SHORT_DESCRIPTION_KEY, "A".repeat(151)));
    }

    @Test
    void normalizeLongDescriptionValidatesLength() {
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.LONG_DESCRIPTION_KEY, "Long desc"))
                .isEqualTo("Long desc");

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.LONG_DESCRIPTION_KEY, "A".repeat(1501)));
    }

    @Test
    void normalizeColorValidatesHexFormat() {
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.COLOR_KEY, "#3A86FF"))
                .isEqualTo("#3A86FF");

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.COLOR_KEY, "red"));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.COLOR_KEY, "#123"));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.COLOR_KEY, 123456));
    }

    @Test
    void normalizeModalityValidatesEnumValues() {
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.MODALITY_KEY, "PRESENTIAL"))
                .isEqualTo("PRESENTIAL");
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.MODALITY_KEY, "VIRTUAL"))
                .isEqualTo("VIRTUAL");
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.MODALITY_KEY, "HYBRID"))
                .isEqualTo("HYBRID");

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.MODALITY_KEY, "REMOTE"));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.MODALITY_KEY, null));
    }

    @Test
    void normalizeVisibilityValidatesAllowedValues() {
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.VISIBILITY_KEY, "PUBLIC"))
                .isEqualTo("PUBLIC");
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.VISIBILITY_KEY, "PRIVATE"))
                .isEqualTo("PRIVATE");

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.VISIBILITY_KEY, "INTERNAL"));
    }

    @Test
    void normalizeTagsSupportsListAndCommaSeparatedString() {
        Object fromList = CohortSettingsValidator.normalize(CohortSettingsValidator.TAGS_KEY, List.of("tag1", " tag2 ", ""));
        assertThat(fromList).isEqualTo(List.of("tag1", "tag2"));

        Object fromString = CohortSettingsValidator.normalize(CohortSettingsValidator.TAGS_KEY, "tagA, tagB, , tagC ");
        assertThat(fromString).isEqualTo(List.of("tagA", "tagB", "tagC"));

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.TAGS_KEY, 123));
    }

    @Test
    void normalizeTimesValidatesHHmmPattern() {
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.START_TIME_KEY, "08:30"))
                .isEqualTo("08:30");
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.END_TIME_KEY, "23:59"))
                .isEqualTo("23:59");

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.START_TIME_KEY, "24:00"));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.END_TIME_KEY, "8:30"));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.START_TIME_KEY, 830));
    }

    @Test
    void normalizeClassDaysValidatesIsoDaysWithoutDuplicates() {
        Object fromList = CohortSettingsValidator.normalize(
                CohortSettingsValidator.CLASS_DAYS_KEY, List.of("MONDAY", "WEDNESDAY"));
        assertThat(fromList).isEqualTo(List.of("MONDAY", "WEDNESDAY"));

        Object caseAndWhitespace = CohortSettingsValidator.normalize(
                CohortSettingsValidator.CLASS_DAYS_KEY, List.of("  tuesday ", "thursday  ", ""));
        assertThat(caseAndWhitespace).isEqualTo(List.of("TUESDAY", "THURSDAY"));

        Object emptyList = CohortSettingsValidator.normalize(
                CohortSettingsValidator.CLASS_DAYS_KEY, List.of());
        assertThat(emptyList).isEqualTo(List.of());

        Object fromString = CohortSettingsValidator.normalize(
                CohortSettingsValidator.CLASS_DAYS_KEY, "FRIDAY, SATURDAY");
        assertThat(fromString).isEqualTo(List.of("FRIDAY", "SATURDAY"));

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.CLASS_DAYS_KEY,
                        List.of("MONDAY", "INVALID_DAY")));

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.CLASS_DAYS_KEY,
                        List.of("MONDAY", "monday")));

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.CLASS_DAYS_KEY,
                        List.of("WEDNESDAY", "WEDNESDAY")));

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.CLASS_DAYS_KEY,
                        List.of("MONDAY", 123)));

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.CLASS_DAYS_KEY, 123));
    }

    @Test
    void normalizeClassroomValidatesLength() {
        assertThat(CohortSettingsValidator.normalize(CohortSettingsValidator.CLASSROOM_KEY, "Lab 4"))
                .isEqualTo("Lab 4");

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.CLASSROOM_KEY, "A".repeat(201)));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortSettingsValidator.CLASSROOM_KEY, 404));
    }

    @Test
    void normalizeDatesValidatesIsoLocalDate() {
        assertThat(CohortSettingsValidator.normalize(CohortEnrollmentRules.ENROLLMENT_START_DATE_KEY, "2026-03-01"))
                .isEqualTo("2026-03-01");
        assertThat(CohortSettingsValidator.normalize(CohortEnrollmentRules.ENROLLMENT_DEADLINE_KEY, "2026-03-31"))
                .isEqualTo("2026-03-31");

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortEnrollmentRules.ENROLLMENT_START_DATE_KEY, "not-a-date"));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortEnrollmentRules.ENROLLMENT_DEADLINE_KEY, 20260331));
    }

    @Test
    void normalizeMaxStudentsValidatesBounds() {
        assertThat(CohortSettingsValidator.normalize(CohortEnrollmentRules.MAX_STUDENTS_KEY, 100))
                .isEqualTo(100);
        assertThat(CohortSettingsValidator.normalize(CohortEnrollmentRules.MAX_STUDENTS_KEY, 1))
                .isEqualTo(1);
        assertThat(CohortSettingsValidator.normalize(CohortEnrollmentRules.MAX_STUDENTS_KEY, 350))
                .isEqualTo(350);

        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortEnrollmentRules.MAX_STUDENTS_KEY, 0));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortEnrollmentRules.MAX_STUDENTS_KEY, 351));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortEnrollmentRules.MAX_STUDENTS_KEY, "100"));
    }

    @Test
    void normalizeInvitationRulesValidatesBounds() {
        assertThat(CohortSettingsValidator.normalize(CohortInvitationRules.LINK_TTL_HOURS_KEY, 24))
                .isEqualTo(24);
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortInvitationRules.LINK_TTL_HOURS_KEY,
                        CohortInvitationRules.MIN_LINK_TTL_HOURS - 1));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortInvitationRules.LINK_TTL_HOURS_KEY,
                        CohortInvitationRules.MAX_LINK_TTL_HOURS + 1));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortInvitationRules.LINK_TTL_HOURS_KEY, "24"));

        assertThat(CohortSettingsValidator.normalize(CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY, 3))
                .isEqualTo(3);
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY,
                        CohortInvitationRules.MIN_REGISTRATION_ALERT_DAYS - 1));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY,
                        CohortInvitationRules.MAX_REGISTRATION_ALERT_DAYS + 1));
        assertThrows(ResponseStatusException.class, () ->
                CohortSettingsValidator.normalize(CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY, "3"));
    }

    @Test
    void normalizeCustomUnknownKeyReturnsValueAsIs() {
        Object val = CohortSettingsValidator.normalize("customCustomKey", "customValue");
        assertThat(val).isEqualTo("customValue");

        Object intVal = CohortSettingsValidator.normalize("customNum", 42);
        assertThat(intVal).isEqualTo(42);
    }
}
