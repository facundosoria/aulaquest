package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-20.1: esquema de {@code badge} y {@code badge_award} sobre la migración
 * real (Flyway en H2). Cubre las restricciones de la tabla, no reglas de
 * servicio: los criterios válidos son de T-20.3 y el alta del catálogo de T-20.2.
 */
@SpringBootTest
class BadgeSchemaTest {

    @Autowired
    private BadgeRepository badges;

    @Autowired
    private BadgeAwardRepository awards;

    @Autowired
    private JdbcTemplate jdbc;

    private final UUID cohort = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @Test
    void teacherBadgeIsSavedWithItsCohort() {
        BadgeEntity saved = badges.saveAndFlush(badge(BadgeOrigin.TEACHER, cohort));

        BadgeEntity found = badges.findById(saved.getId()).orElseThrow();
        assertEquals(cohort, found.getCourseCohortId());
        assertEquals(BadgeCriterion.MIN_XP, found.getCriterion());
        assertEquals(500, found.getCriterionValue());
        assertEquals("generic_star", found.getIconCode());
    }

    @Test
    // Las insignias del sistema son globales: no deben contaminar otros tests.
    @Transactional
    void systemBadgeIsSavedWithoutCohort() {
        BadgeEntity saved = badges.saveAndFlush(badge(BadgeOrigin.SYSTEM, null));
        try {
            assertTrue(badges.findById(saved.getId()).isPresent());
        } finally {
            retire(saved);
        }
    }

    @Test
    void teacherBadgeWithoutCohortIsRejected() {
        assertThrows(DataIntegrityViolationException.class,
                () -> badges.saveAndFlush(badge(BadgeOrigin.TEACHER, null)));
    }

    @Test
    void systemBadgeWithCohortIsRejected() {
        assertThrows(DataIntegrityViolationException.class,
                () -> badges.saveAndFlush(badge(BadgeOrigin.SYSTEM, cohort)));
    }

    @Test
    void perNodeBadgeWithoutNodeIsRejected() {
        BadgeEntity perNode = badge(BadgeOrigin.TEACHER, cohort);
        perNode.setType(BadgeType.PER_NODE);

        assertThrows(DataIntegrityViolationException.class, () -> badges.saveAndFlush(perNode));
    }

    @Test
    void sameBadgeIsAwardedOnlyOncePerStudentAndCohort() {
        UUID badgeId = badges.saveAndFlush(badge(BadgeOrigin.TEACHER, cohort)).getId();
        awards.saveAndFlush(award(cohort, badgeId));

        assertThrows(DataIntegrityViolationException.class, () -> awards.saveAndFlush(award(cohort, badgeId)));
    }

    @Test
    // El rollback también elimina los otorgamientos del fixture global.
    @Transactional
    void systemBadgeCanBeAwardedOncePerCohort() {
        BadgeEntity saved = badges.saveAndFlush(badge(BadgeOrigin.SYSTEM, null));
        try {
            UUID badgeId = saved.getId();
            awards.saveAndFlush(award(cohort, badgeId));

            assertDoesNotThrow(() -> awards.saveAndFlush(award(UUID.randomUUID(), badgeId)));
        } finally {
            retire(saved);
        }
    }

    @Test
    void softDeletedAwardStillBlocksASecondAward() {
        UUID badgeId = badges.saveAndFlush(badge(BadgeOrigin.TEACHER, cohort)).getId();
        BadgeAwardEntity first = awards.saveAndFlush(award(cohort, badgeId));
        first.softDelete();
        awards.saveAndFlush(first);

        assertThrows(DataIntegrityViolationException.class, () -> awards.saveAndFlush(award(cohort, badgeId)));
    }

    @Test
    void softDeletedBadgeIsHiddenButKeptInTheTable() {
        BadgeEntity saved = badges.saveAndFlush(badge(BadgeOrigin.TEACHER, cohort));
        saved.softDelete();
        badges.saveAndFlush(saved);

        assertTrue(badges.findById(saved.getId()).isEmpty());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM badge WHERE id = ?", Integer.class,
                saved.getId()));
    }

    private BadgeEntity badge(BadgeOrigin origin, UUID courseCohortId) {
        BadgeEntity badge = new BadgeEntity();
        badge.setOrigin(origin);
        badge.setCourseCohortId(courseCohortId);
        badge.setType(BadgeType.CROSS_CUTTING);
        badge.setName("Insignia-" + UUID.randomUUID());
        badge.setCriterion(BadgeCriterion.MIN_XP);
        badge.setCriterionValue(500);
        badge.setIconCode("generic_star");
        return badge;
    }

    private BadgeAwardEntity award(UUID courseCohortId, UUID badgeId) {
        return BadgeAwardEntity.builder()
                .courseCohortId(courseCohortId)
                .studentId(student)
                .badgeId(badgeId)
                .awardedAt(Instant.now())
                .build();
    }

    private void retire(BadgeEntity badge) {
        badge.softDelete();
        badges.saveAndFlush(badge);
    }
}
