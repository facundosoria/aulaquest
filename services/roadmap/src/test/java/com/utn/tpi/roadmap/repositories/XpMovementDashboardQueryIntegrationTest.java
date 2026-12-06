package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.XpMovementEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import com.utn.tpi.roadmap.common.time.StudentZone;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Consultas del dashboard sobre {@code xp_movement} (#309): un movimiento que
 * no suma al curso (roadmap ROADMAP) cuenta como actividad, pero no como XP del curso.
 */
// H2 casts TIMESTAMP WITH TIME ZONE to DATE in the session zone, unlike PostgreSQL.
// Keep this test's pool in the requested calendar zone even when the JVM runs in UTC.
@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql="
        + "SET TIME ZONE 'America/Argentina/Buenos_Aires'")
@Transactional
class XpMovementDashboardQueryIntegrationTest {

    @Autowired
    private XpMovementRepository movements;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void personalDailyQueryIsIsolatedAndUsesLocalMidnightAndSignedCorrections() {
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        at(course, student, 100, true, "2026-10-23T03:00:00Z");
        atCorrection(course, student, -20, true, "2026-10-24T02:59:59Z");
        at(course, student, 900, true, "2026-10-23T02:59:59Z");
        at(course, student, 800, true, "2026-10-24T03:00:00Z");
        at(course, UUID.randomUUID(), 700, true, "2026-10-23T12:00:00Z");
        at(UUID.randomUUID(), student, 600, true, "2026-10-23T12:00:00Z");
        at(course, student, 500, false, "2026-10-23T12:00:00Z");
        XpMovementEntity deleted = at(course, student, 400, true, "2026-10-23T12:00:00Z");
        deleted.softDelete();
        movements.saveAndFlush(deleted);

        List<Object[]> rows = movements.findStudentDailyXp(course, student, Instant.parse("2026-10-23T03:00:00Z"),
                Instant.parse("2026-10-24T03:00:00Z"), StudentZone.ID.getId(),
                com.utn.tpi.roadmap.support.TestOrganization.ID);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)[0].toString()).isEqualTo("2026-10-23");
        assertThat(((Number) rows.get(0)[1]).longValue()).isEqualTo(80);
    }

    private XpMovementEntity at(UUID course, UUID student, long xp, boolean counted, String instant) {
        return saveAt(movement(course, student, xp, counted), instant);
    }

    private XpMovementEntity atCorrection(UUID course, UUID student, long xp, boolean counted, String instant) {
        XpMovementEntity correction = XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(course)
                .studentId(student)
                .challengeId(UUID.randomUUID())
                .attemptId(UUID.randomUUID())
                .resultRevision(2)
                .status("APPROVED")
                .xp(xp)
                .countedInCourse(counted)
                .build();
        return saveAt(correction, instant);
    }

    private XpMovementEntity saveAt(XpMovementEntity source, String instant) {
        XpMovementEntity movement = movements.saveAndFlush(source);
        jdbc.update("UPDATE xp_movement SET recorded_at = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.parse(instant)), movement.getId());
        return movement;
    }

    @Test
    void movementOutsideCourseXpCountsAsActivityWithZeroCourseXp() {
        UUID course = UUID.randomUUID();
        UUID inCourse = UUID.randomUUID();
        UUID ownRoadmapOnly = UUID.randomUUID();
        movements.save(movement(course, inCourse, 100, true));
        movements.save(movement(course, ownRoadmapOnly, 50, false));
        Instant since = Instant.now().minus(1, ChronoUnit.HOURS);

        assertThat(movements.findStudentIdsWithMovementSince(course, since))
                .containsExactlyInAnyOrder(inCourse, ownRoadmapOnly);
        List<Object[]> rows = movements.findCourseMovementsBetween(course, since,
                Instant.now().plus(1, ChronoUnit.HOURS));
        assertThat(rows).hasSize(2);
        assertThat(rows.stream().mapToLong(row -> ((Number) row[2]).longValue()).sum()).isEqualTo(100L);
    }

    @Test
    void rectificationAloneIsNotStudentActivity() {
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        movements.save(rectification(course, student));

        assertThat(movements.findStudentIdsWithMovementSince(course, Instant.now().minus(1, ChronoUnit.HOURS)))
                .doesNotContain(student);
    }

    /** Movimiento mínimo de la cohorte. */
    private static XpMovementEntity movement(UUID course, UUID student, long xp, boolean countedInCourse) {
        return XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(course)
                .studentId(student)
                .challengeId(UUID.randomUUID())
                .xp(xp)
                .countedInCourse(countedInCourse)
                .build();
    }

    private static XpMovementEntity rectification(UUID course, UUID student) {
        return XpMovementEntity.builder().eventId(UUID.randomUUID()).courseCohortId(course).studentId(student)
                .challengeId(UUID.randomUUID()).attemptId(UUID.randomUUID()).resultRevision(2).status("APPROVED")
                .xp(-100).countedInCourse(true).build();
    }
}
