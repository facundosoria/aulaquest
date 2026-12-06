package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-20.7: la migración V17 carga las 12 insignias fijas del sistema y V61 suma
 * las tres de racha (HU-73, T-73.4), una por hito (30, 60 y 90 días). Otros
 * tests también crean insignias del sistema, así que se buscan por su id fijo.
 */
@SpringBootTest
class SystemBadgesTest {

    /** Prefijo de los ids fijos de la V17. */
    private static final String ID_PREFIX = "b0d6e000-0000-4000-8000-0000000000";

    /** Insignias del sistema vigentes: las 8 sin número y la del tutorial del IDE; las 7 con valor las retiró la V79. */
    private static final int SYSTEM_BADGE_COUNT = 9;

    /** Las 7 insignias con número que la V79 dio de baja: XP, nivel y racha. */
    private static final int RETIRED_BADGE_COUNT = 7;

    @Autowired
    private BadgeRepository badges;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theSystemBadgesAreLoadedWithTheirCriterion() {
        Map<String, BadgeEntity> byIcon = systemBadges().stream()
                .collect(Collectors.toMap(BadgeEntity::getIconCode, Function.identity()));

        assertEquals(SYSTEM_BADGE_COUNT, systemBadges().size());
        assertCriterion(byIcon, "badge_first_steps", BadgeCriterion.SPECIFIC_MANDATORY_NODE, null);
        assertCriterion(byIcon, "badge_explorer", BadgeCriterion.OPTIONAL_NODE_COMPLETED, null);
        assertCriterion(byIcon, "badge_marathon", BadgeCriterion.SECTION_IN_ONE_DAY, null);
        assertCriterion(byIcon, "badge_pioneer", BadgeCriterion.FIRST_ON_NODE, null);
        assertCriterion(byIcon, "badge_perfect_section", BadgeCriterion.SECTION_NO_LIVES_LOST, null);
        assertCriterion(byIcon, "badge_first_try", BadgeCriterion.NODE_NO_RETRIES, null);
        assertCriterion(byIcon, "badge_second_chance", BadgeCriterion.LIFE_RECOVERED, null);
        assertCriterion(byIcon, "badge_elite_zone", BadgeCriterion.ZONE_P90, null);
        assertCriterion(byIcon, "badge_ide_tutorial", BadgeCriterion.IDE_TUTORIAL_COMPLETED, null);
    }

    /** V79: las 7 con valor siguen en la tabla (hay premios que las referencian) pero dadas de baja. */
    @Test
    void theValuedSystemBadgesAreRetiredNotDeleted() {
        Integer retired = jdbc.queryForObject(
                "SELECT COUNT(*) FROM badge WHERE origin = 'SYSTEM' AND deleted_at IS NOT NULL "
                        + "AND criterion IN ('MIN_XP', 'LEVEL_REACHED', 'MAX_STREAK') "
                        + "AND CAST(id AS VARCHAR(36)) LIKE ?", Integer.class, ID_PREFIX + "%");

        assertEquals(RETIRED_BADGE_COUNT, retired);
        assertTrue(systemBadges().stream().noneMatch(badge -> badge.getCriterionValue() != null));
    }

    @Test
    void systemBadgesAreGlobalAndCrossCutting() {
        for (BadgeEntity badge : systemBadges()) {
            assertEquals(BadgeOrigin.SYSTEM, badge.getOrigin());
            assertEquals(BadgeType.CROSS_CUTTING, badge.getType());
            assertNull(badge.getCourseCohortId());
            assertNull(badge.getNodeId());
            assertTrue(badge.getName() != null && !badge.getName().isBlank());
        }
    }

    /** Las ve cualquier cohorte, junto con las propias (CA1 de HU-20). */
    @Test
    void anyCohortSeesTheSystemBadges() {
        List<UUID> visible = badges.findByCourseCohortIdIsNullOrCourseCohortId(UUID.randomUUID()).stream()
                .map(BadgeEntity::getId)
                .toList();

        systemBadges().forEach(badge -> assertTrue(visible.contains(badge.getId())));
    }

    private List<BadgeEntity> systemBadges() {
        return badges.findAll().stream()
                .filter(badge -> badge.getId().toString().startsWith(ID_PREFIX))
                .toList();
    }

    private static void assertCriterion(Map<String, BadgeEntity> byIcon, String iconCode,
                                        BadgeCriterion criterion, Integer value) {
        BadgeEntity badge = byIcon.get(iconCode);
        assertEquals(criterion, badge.getCriterion(), iconCode);
        assertEquals(value, badge.getCriterionValue(), iconCode);
    }
}
