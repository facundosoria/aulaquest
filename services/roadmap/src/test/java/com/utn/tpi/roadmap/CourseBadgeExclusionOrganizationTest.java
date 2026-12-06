package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.CourseBadgeExclusionEntity;
import com.utn.tpi.roadmap.repositories.CourseBadgeExclusionRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Las insignias apagadas pertenecen a una organización: la toma del contexto, no la elige el
 * llamador, y otra organización no las ve. Sin organización no se guarda nada.
 */
@SpringBootTest
class CourseBadgeExclusionOrganizationTest {

    /** Explorador (V17): una de las 8 insignias fijas del sistema. */
    private static final UUID SYSTEM_BADGE = UUID.fromString("b0d6e000-0000-4000-8000-000000000006");

    @Autowired
    private CourseBadgeExclusionRepository exclusions;

    @Autowired
    private JdbcTemplate jdbc;

    private final UUID cohort = UUID.randomUUID();

    /** El contexto es por hilo: uno nuevo no tiene organización, y entonces no se guarda nada. */
    @Test
    void withoutAnOrganizationNothingIsSaved() throws Exception {
        ExecutorService withoutContext = Executors.newSingleThreadExecutor();
        try {
            Future<?> attempt = withoutContext.submit(() -> exclusions.saveAndFlush(exclusion()));

            assertThrows(ExecutionException.class, attempt::get);
        } finally {
            withoutContext.shutdownNow();
        }
    }

    @Test
    void theExclusionTakesTheOrganizationOfTheContext() {
        OrganizationContext.withOrganization(TestOrganization.ID, () -> exclusions.saveAndFlush(exclusion()));

        UUID stored = jdbc.queryForObject(
                "SELECT organization_id FROM course_badge_exclusion WHERE course_cohort_id = ?",
                UUID.class, cohort);
        assertEquals(TestOrganization.ID, stored);
    }

    @Test
    void anotherOrganizationDoesNotSeeIt() {
        OrganizationContext.withOrganization(TestOrganization.ID, () -> exclusions.saveAndFlush(exclusion()));

        List<UUID> mine = OrganizationContext.withOrganization(TestOrganization.ID,
                () -> exclusions.findBadgeIdsByCourseCohortId(cohort));
        List<UUID> theirs = OrganizationContext.withOrganization(UUID.randomUUID(),
                () -> exclusions.findBadgeIdsByCourseCohortId(cohort));

        assertTrue(mine.contains(SYSTEM_BADGE));
        assertTrue(theirs.isEmpty());
    }

    private CourseBadgeExclusionEntity exclusion() {
        return CourseBadgeExclusionEntity.builder()
                .courseCohortId(cohort)
                .badgeId(SYSTEM_BADGE)
                .createdAt(Instant.now())
                .build();
    }
}
