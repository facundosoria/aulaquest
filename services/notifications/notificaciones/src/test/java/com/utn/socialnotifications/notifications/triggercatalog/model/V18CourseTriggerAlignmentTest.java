package com.utn.socialnotifications.notifications.triggercatalog.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Pins down that the course trigger points at an event the courses domain actually publishes.
 *
 * <p>V12 seeded COURSE_CREATED and COURSE_ARCHIVED, which was the reasonable guess before Tema 02
 * documented its events. Neither is emitted by anyone, so the trigger stayed active and silently
 * never fired — the kind of defect that surfaces only when somebody asks why a notification never
 * arrived.
 */
class V18CourseTriggerAlignmentTest {

    private static final String MIGRATION = "db/migration/V18__course_triggers_match_real_events.sql";

    private String migrationSql() {
        try {
            return new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + MIGRATION, exception);
        }
    }

    @Test
    void repointsTheTriggerAtTheRealEvent() {
        String sql = migrationSql();
        assertTrue(sql.contains("SET trigger_id = 'COURSE_COHORT_ACTIVATED'"),
                "the trigger must name the event Tema 02 actually emits");
        assertTrue(sql.contains("WHERE trigger_id = 'COURSE_CREATED'"),
                "it must replace the name nobody publishes");
    }

    @Test
    void seedsAnApprovedTemplateForTheRealEvent() {
        String sql = migrationSql();
        assertTrue(sql.contains("'TPL_COURSE_COHORT_ACTIVATED'"), "the trigger needs its template");
        assertTrue(sql.contains("'COURSE_COHORT_ACTIVATED', 'Comisión activada'"),
                "the template must be bound to the real event type");
        assertTrue(sql.contains("'APROBADA'"), "the trigger API only accepts approved templates");
    }

    @Test
    void retiresTheTemplateOfTheEventThatIsNeverEmitted() {
        assertTrue(migrationSql().contains("SET status = 'DEPRECADA'"),
                "the old template must stop being usable");
    }

    @Test
    void leavesTheArchivedTriggerAloneUntilItHasAProducer() {
        assertFalse(migrationSql().contains("SET trigger_id = 'COURSE_COHORT_ARCHIVED'"),
                "Tema 02 declares that event but no producer publishes it yet, so there is nothing "
                        + "to point the trigger at");
    }
}
