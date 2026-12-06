package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.ChestXpFixtures.badge;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * #476: el XP de un cofre de Mercado solo evalúa las insignias de umbral
 * ({@code MIN_XP} y {@code LEVEL_REACHED}). Las de nodo, intento, sección o
 * racha quedan afuera aunque el alumno las cumpliera: comprar XP no es avance.
 */
@ExtendWith(MockitoExtension.class)
class BadgeEvaluatorXpThresholdsTest {

    @Mock
    private BadgeRepository badges;

    @Mock
    private BadgeAwardRepository awards;

    @Mock
    private BadgeCriteriaChecks checks;

    @Mock
    private BadgeEventService badgeEvents;

    @Mock
    private NodeRepository nodes;

    @Mock
    private StudentCourseRepository studentCourses;

    private BadgeEvaluator evaluator;

    private OrganizationContext.Scope organization;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        organization = OrganizationContext.open(TestOrganization.ID);
        evaluator = new BadgeEvaluator(badges, awards, checks, badgeEvents, nodes, studentCourses);
        when(awards.findBadgeIdsIncludingDeleted(course, student, TestOrganization.ID)).thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        organization.close();
    }

    private void catalog(BadgeEntity... entries) {
        when(badges.findActiveForOrganization(TestOrganization.ID, course)).thenReturn(List.of(entries));
    }

    @Nested
    @DisplayName("insignias de umbral")
    class ThresholdBadges {

        @Test
        @DisplayName("MIN_XP se otorga con el XP total después del premio y avisa BADGE_AWARDED")
        void minXpIsAwardedWithTheNewTotal() {
            BadgeEntity minXp = badge(course, BadgeType.CROSS_CUTTING, BadgeCriterion.MIN_XP, 500);
            catalog(minXp);
            when(checks.hasMinXp(630L, 500)).thenReturn(true);

            List<UUID> awarded = evaluator.awardXpThresholds(course, student, 630L);

            assertEquals(List.of(minXp.getId()), awarded);
            ArgumentCaptor<BadgeAwardEntity> saved = ArgumentCaptor.forClass(BadgeAwardEntity.class);
            verify(awards).save(saved.capture());
            assertEquals(minXp.getId(), saved.getValue().getBadgeId());
            assertEquals(student, saved.getValue().getStudentId());
            verify(badgeEvents).badgeAwarded(course, student, minXp.getId());
        }

        @Test
        @DisplayName("LEVEL_REACHED consulta la curva de la cohorte con el XP total")
        void levelReachedUsesTheCohortCurve() {
            BadgeEntity level = badge(course, BadgeType.CROSS_CUTTING, BadgeCriterion.LEVEL_REACHED, 3);
            catalog(level);
            when(checks.hasReachedLevel(course, 1200L, 3)).thenReturn(true);

            assertEquals(List.of(level.getId()), evaluator.awardXpThresholds(course, student, 1200L));
        }

        @Test
        @DisplayName("un umbral que el premio no alcanza no otorga nada")
        void aThresholdNotReachedAwardsNothing() {
            catalog(badge(course, BadgeType.CROSS_CUTTING, BadgeCriterion.MIN_XP, 1000),
                    badge(course, BadgeType.CROSS_CUTTING, BadgeCriterion.LEVEL_REACHED, 5));
            when(checks.hasMinXp(999L, 1000)).thenReturn(false);
            when(checks.hasReachedLevel(course, 999L, 5)).thenReturn(false);

            assertTrue(evaluator.awardXpThresholds(course, student, 999L).isEmpty());
            verify(awards, never()).save(any());
            verifyNoInteractions(badgeEvents);
        }

        @Test
        @DisplayName("una insignia que el alumno ya tiene, aun dada de baja, no se vuelve a otorgar")
        void anOwnedBadgeIsNotAwardedTwice() {
            BadgeEntity minXp = badge(course, BadgeType.CROSS_CUTTING, BadgeCriterion.MIN_XP, 100);
            catalog(minXp);
            when(awards.findBadgeIdsIncludingDeleted(course, student, TestOrganization.ID))
                    .thenReturn(List.of(minXp.getId().toString()));

            assertTrue(evaluator.awardXpThresholds(course, student, 5000L).isEmpty());
            verifyNoInteractions(checks);
            verify(awards, never()).save(any());
        }
    }

    @Nested
    @DisplayName("insignias que no son de umbral")
    class OtherBadges {

        @ParameterizedTest(name = "{0} no se evalúa")
        @EnumSource(value = BadgeCriterion.class, mode = EnumSource.Mode.EXCLUDE,
                names = {"MIN_XP", "LEVEL_REACHED"})
        @DisplayName("ningún otro criterio se evalúa con el XP de cofre")
        void otherCriteriaAreNeverChecked(BadgeCriterion criterion) {
            catalog(badge(course, BadgeType.CROSS_CUTTING, criterion, 1));

            assertTrue(evaluator.awardXpThresholds(course, student, 10_000L).isEmpty());
            verifyNoInteractions(checks);
            verify(awards, never()).save(any());
        }

        @Test
        @DisplayName("una PER_NODE sin criterio no se otorga ni consulta si el nodo está completo")
        void perNodeBadgeWithoutCriterionIsSkipped() {
            BadgeEntity perNode = badge(course, BadgeType.PER_NODE, null, null);
            perNode.setNodeId(UUID.randomUUID());
            catalog(perNode);

            assertTrue(evaluator.awardXpThresholds(course, student, 10_000L).isEmpty());
            verifyNoInteractions(checks, nodes);
        }

        @Test
        @DisplayName("en un catálogo mixto solo sale la de umbral cumplida")
        void aMixedCatalogAwardsOnlyTheThreshold() {
            BadgeEntity minXp = badge(course, BadgeType.CROSS_CUTTING, BadgeCriterion.MIN_XP, 200);
            BadgeEntity mandatory = badge(course, BadgeType.PER_NODE, BadgeCriterion.SPECIFIC_MANDATORY_NODE, null);
            BadgeEntity streak = badge(course, BadgeType.CROSS_CUTTING, BadgeCriterion.MAX_STREAK, 3);
            catalog(mandatory, minXp, streak);
            when(checks.hasMinXp(250L, 200)).thenReturn(true);

            assertEquals(List.of(minXp.getId()), evaluator.awardXpThresholds(course, student, 250L));
            verify(badgeEvents).badgeAwarded(course, student, minXp.getId());
            verify(badgeEvents, never()).badgeAwarded(course, student, mandatory.getId());
            verify(badgeEvents, never()).badgeAwarded(course, student, streak.getId());
        }
    }
}
