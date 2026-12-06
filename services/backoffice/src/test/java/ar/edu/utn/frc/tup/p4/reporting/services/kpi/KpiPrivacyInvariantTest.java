package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Structural guard of RF-ENC-04 and of the anti-comparison rule (D-06): the
 * KPI types can only carry aggregates. If someone later adds an author, a
 * teacher or a precise timestamp to them, this test fails.
 */
@Tag("unit")
@Tag("anonymity")
class KpiPrivacyInvariantTest {

    /** Name fragments that would identify a respondent, a teacher or an exact moment. */
    private static final List<String> FORBIDDEN_FRAGMENTS = List.of(
            "author", "student", "respondent", "user", "teacher", "professor",
            "timestamp", "createdat", "submittedat", "answeredat", "occurredat", "receivedat");

    private static final List<Class<? extends Record>> KPI_TYPES = List.of(
            SurveyCounts.class, CsatKpiResult.class, CourseSurveyCounts.class,
            CourseCsatKpi.class, PlatformCsatResult.class, NpsCounts.class,
            ParticipationKpi.class, NpsKpi.class, CsatTargets.class);

    private static boolean isForbidden(String name) {
        if ("eligibleStudents".equalsIgnoreCase(name)) {
            return false;
        }
        return FORBIDDEN_FRAGMENTS.stream()
                .anyMatch(fragment -> name.toLowerCase(Locale.ROOT).contains(fragment));
    }

    @Test
    @Tag("anonymity")
    @DisplayName("No KPI type carries an author, a teacher or a precise timestamp")
    void recordComponents_kpiTypes_haveNoIdentityOrTimestampFields() {
        // GIVEN: the aggregate records
        List<Class<? extends Record>> types = KPI_TYPES;

        // WHEN
        List<String> offending = types.stream()
                .flatMap(type -> Arrays.stream(type.getRecordComponents())
                        .map(RecordComponent::getName)
                        .filter(KpiPrivacyInvariantTest::isForbidden)
                        .map(name -> type.getSimpleName() + "." + name))
                .toList();

        // THEN
        assertTrue(offending.isEmpty(), "Identifying fields found: " + offending);
    }

    @Test
    @Tag("anonymity")
    @DisplayName("The KPI types are all immutable records")
    void isRecord_kpiTypes_isTrueForEveryType() {
        // GIVEN: the aggregate records
        List<Class<? extends Record>> types = KPI_TYPES;

        // WHEN
        List<String> notRecords = types.stream()
                .filter(type -> !type.isRecord())
                .map(Class::getSimpleName)
                .toList();

        // THEN: a record cannot hide extra mutable state behind its components
        assertTrue(notRecords.isEmpty(), "These KPI types must be records: " + notRecords);
    }
}
