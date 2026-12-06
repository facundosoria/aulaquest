package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.support.TestOrganization;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Regression for the {@code xp-timeline} query on PostgreSQL: Hibernate binds each
 * occurrence of the zone parameter separately, so the {@code GROUP BY} clause cannot
 * repeat the {@code CAST(recorded_at AT TIME ZONE :zone AS DATE)} expression.
 * H2 accepts that query, which is why the regular suite never caught the 500.
 */
@SpringBootTest
class StudentDailyXpPostgresTest {

    /** Same image as the local compose file. */
    private static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("postgres:16-alpine");

    private static final boolean DOCKER_AVAILABLE = DockerClientFactory.instance().isDockerAvailable();

    private static final GenericContainer<?> POSTGRES = new GenericContainer<>(POSTGRES_IMAGE)
            .withEnv("POSTGRES_DB", "roadmap")
            .withEnv("POSTGRES_USER", "roadmap")
            .withEnv("POSTGRES_PASSWORD", "roadmap")
            .withExposedPorts(5432);

    static {
        if (DOCKER_AVAILABLE) {
            POSTGRES.start();
        }
    }

    @Autowired
    private XpMovementRepository movements;

    @Autowired
    private JdbcTemplate jdbc;

    /** Points the application context at the container so Flyway applies the real schema. */
    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        if (DOCKER_AVAILABLE) {
            registry.add("spring.datasource.url", () -> "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                    + POSTGRES.getMappedPort(5432) + "/roadmap");
            registry.add("spring.datasource.username", () -> "roadmap");
            registry.add("spring.datasource.password", () -> "roadmap");
        }
    }

    @Test
    @Transactional
    void groupsSignedXpByLocalDayOnPostgres() {
        assumeTrue(DOCKER_AVAILABLE, "Docker is required for the PostgreSQL regression");
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        at(course, student, 100, true, "2026-10-23T03:00:00Z");
        correction(course, student, -20, "2026-10-24T02:59:59Z");
        at(course, student, 900, true, "2026-10-23T02:59:59Z");
        at(course, student, 800, true, "2026-10-25T03:00:00Z");
        at(course, student, 50, true, "2026-10-24T12:00:00Z");
        at(course, UUID.randomUUID(), 700, true, "2026-10-23T12:00:00Z");
        at(UUID.randomUUID(), student, 600, true, "2026-10-23T12:00:00Z");
        at(course, student, 500, false, "2026-10-23T12:00:00Z");
        XpMovementEntity deleted = at(course, student, 400, true, "2026-10-23T12:00:00Z");
        deleted.softDelete();
        movements.saveAndFlush(deleted);

        List<Object[]> rows = movements.findStudentDailyXp(course, student,
                Instant.parse("2026-10-23T03:00:00Z"), Instant.parse("2026-10-25T03:00:00Z"),
                StudentZone.ID.getId(), TestOrganization.ID);

        Map<String, Long> xpByDay = rows.stream().collect(Collectors.toMap(
                row -> row[0].toString(), row -> ((Number) row[1]).longValue()));
        assertThat(xpByDay).containsExactlyInAnyOrderEntriesOf(Map.of("2026-10-23", 80L, "2026-10-24", 50L));
    }

    private XpMovementEntity at(UUID course, UUID student, long xp, boolean counted, String instant) {
        return saveAt(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(course)
                .studentId(student)
                .challengeId(UUID.randomUUID())
                .xp(xp)
                .countedInCourse(counted)
                .build(), instant);
    }

    private XpMovementEntity correction(UUID course, UUID student, long xp, String instant) {
        return saveAt(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(course)
                .studentId(student)
                .challengeId(UUID.randomUUID())
                .attemptId(UUID.randomUUID())
                .resultRevision(2)
                .status("APPROVED")
                .xp(xp)
                .countedInCourse(true)
                .build(), instant);
    }

    private XpMovementEntity saveAt(XpMovementEntity source, String instant) {
        XpMovementEntity movement = movements.saveAndFlush(source);
        jdbc.update("UPDATE xp_movement SET recorded_at = ? WHERE id = ?",
                Timestamp.from(Instant.parse(instant)), movement.getId());
        return movement;
    }
}
