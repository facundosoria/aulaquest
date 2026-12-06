package ar.edu.utn.frc.tup.p4.reporting.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import jakarta.persistence.Id;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Structural guard of RF-ENC-04 and RF-ENC-12 on the stored survey summary: it
 * can hold counts only. No author, no teacher and no date or time of any kind,
 * not even the moment of the last update, because comparing two readings would
 * rebuild the precise timestamp of an answer.
 */
@Tag("unit")
@Tag("anonymity")
class SurveySummaryAnonymityTest {

    /** Name fragments that would identify a respondent, a teacher or a moment. */
    private static final List<String> FORBIDDEN_FRAGMENTS = List.of(
            "author", "student", "respondent", "user", "teacher", "professor",
            "timestamp", "created", "updated", "submitted", "answered", "received", "occurred", "date", "time");

    private static boolean isTemporal(Class<?> type) {
        return type.getName().startsWith("java.time.") || Date.class.isAssignableFrom(type);
    }

    private static boolean isForbidden(Field field) {
        if ("eligibleStudents".equals(field.getName())) {
            return false;
        }
        return isTemporal(field.getType()) || FORBIDDEN_FRAGMENTS.stream()
                .anyMatch(fragment -> field.getName().toLowerCase(Locale.ROOT).contains(fragment));
    }

    @Test
    @Tag("anonymity")
    @DisplayName("The summary has no identifying or temporal field")
    void declaredFields_surveySummaryEntity_haveNoIdentityOrTimeFields() {
        // GIVEN: the fields declared by the entity
        Field[] declared = SurveySummary.class.getDeclaredFields();

        // WHEN
        List<String> offending = Arrays.stream(declared)
                .filter(field -> !field.isSynthetic())
                .filter(SurveySummaryAnonymityTest::isForbidden)
                .map(Field::getName)
                .toList();

        // THEN
        assertTrue(offending.isEmpty(), "Identifying or temporal fields found: " + offending);
    }

    @Test
    @Tag("anonymity")
    @DisplayName("The composite key is only the course and the dimension")
    void declaredFields_surveySummaryId_areOnlyCourseAndDimension() {
        // GIVEN: the fields declared by the composite key
        Field[] declared = SurveySummaryId.class.getDeclaredFields();

        // WHEN
        List<String> components = Arrays.stream(declared)
                .filter(field -> !field.isSynthetic())
                .filter(field -> !Modifier.isStatic(field.getModifiers()))
                .map(Field::getName)
                .sorted()
                .toList();

        // THEN
        assertEquals(List.of("courseId", "dimension"), components);
    }

    @Test
    @Tag("anonymity")
    @DisplayName("The NPS summary has no identifying or temporal field")
    void declaredFields_surveyNpsSummaryEntity_haveNoIdentityOrTimeFields() {
        // GIVEN: the fields declared by the NPS summary entity
        Field[] declared = SurveyNpsSummary.class.getDeclaredFields();

        // WHEN
        List<String> offending = Arrays.stream(declared)
                .filter(field -> !field.isSynthetic())
                .filter(SurveySummaryAnonymityTest::isForbidden)
                .map(Field::getName)
                .toList();

        // THEN
        assertTrue(offending.isEmpty(), "Identifying or temporal fields found in NPS summary: " + offending);
    }

    @Test
    @Tag("anonymity")
    @DisplayName("The NPS summary key is the organization and the course id, and nothing about a person")
    void declaredFields_surveyNpsSummary_keyIsOrganizationAndCourse() {
        // GIVEN: the fields declared by SurveyNpsSummary
        Field[] declared = SurveyNpsSummary.class.getDeclaredFields();

        // WHEN
        List<String> idFields = Arrays.stream(declared)
                .filter(field -> field.isAnnotationPresent(Id.class))
                .map(Field::getName)
                .toList();

        // THEN
        assertEquals(List.of("organizationId", "courseId"), idFields);
    }
}
