package com.utn.tpi.roadmap.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** HU-20, T-20.3: los tipos de criterio de insignia y lo que exige cada uno. */
class BadgeCriterionTest {

    @Test
    @DisplayName("son los 10 del front más MAX_STREAK y el del tutorial del IDE, con los mismos nombres")
    void values_should_matchTheCriteriaOfTheFrontPlusStreak() {
        List<String> names = Arrays.stream(BadgeCriterion.values()).map(Enum::name).toList();

        assertEquals(List.of(
                "MIN_XP",
                "SECTION_NO_LIVES_LOST",
                "NODE_NO_RETRIES",
                "LIFE_RECOVERED",
                "LEVEL_REACHED",
                "ZONE_P90",
                "SPECIFIC_MANDATORY_NODE",
                "OPTIONAL_NODE_COMPLETED",
                "SECTION_IN_ONE_DAY",
                "FIRST_ON_NODE",
                "MAX_STREAK",
                "IDE_TUTORIAL_COMPLETED"), names);
    }

    @Test
    @DisplayName("MIN_XP, LEVEL_REACHED, MAX_STREAK y ZONE_P90 piden un valor numérico")
    void requiresValue_should_beTrueForXpLevelStreakAndEliteZone() {
        Set<BadgeCriterion> withValue = EnumSet.noneOf(BadgeCriterion.class);
        for (BadgeCriterion criterion : BadgeCriterion.values()) {
            if (criterion.requiresValue()) {
                withValue.add(criterion);
            }
        }

        assertEquals(
                EnumSet.of(BadgeCriterion.MIN_XP, BadgeCriterion.LEVEL_REACHED, BadgeCriterion.MAX_STREAK,
                        BadgeCriterion.ZONE_P90),
                withValue);
    }

    @Test
    @DisplayName("systemOnly marca los siete criterios que solo traen las insignias fijas")
    void systemOnly_should_markTheSevenCriteriaOfTheFixedBadges() {
        Set<BadgeCriterion> fixed = EnumSet.noneOf(BadgeCriterion.class);
        for (BadgeCriterion criterion : BadgeCriterion.values()) {
            if (criterion.systemOnly()) {
                fixed.add(criterion);
            }
        }

        assertEquals(EnumSet.of(BadgeCriterion.SECTION_NO_LIVES_LOST, BadgeCriterion.NODE_NO_RETRIES,
                BadgeCriterion.LIFE_RECOVERED, BadgeCriterion.OPTIONAL_NODE_COMPLETED,
                BadgeCriterion.SECTION_IN_ONE_DAY, BadgeCriterion.FIRST_ON_NODE,
                BadgeCriterion.IDE_TUTORIAL_COMPLETED), fixed);
    }

    @Test
    @DisplayName("solo SPECIFIC_MANDATORY_NODE pide un nodo")
    void requiresNode_should_beTrueOnlyForSpecificMandatoryNode() {
        Set<BadgeCriterion> withNode = EnumSet.noneOf(BadgeCriterion.class);
        for (BadgeCriterion criterion : BadgeCriterion.values()) {
            if (criterion.requiresNode()) {
                withNode.add(criterion);
            }
        }

        assertEquals(EnumSet.of(BadgeCriterion.SPECIFIC_MANDATORY_NODE), withNode);
    }
}
