package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink.BadgesChanged;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.ChestXpFixtures.badge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * #508: al otorgar una insignia el staff del curso recibe un aviso con el alumno que la ganó. Un solo aviso por
 * evaluación, y ninguno si no se otorgó nada.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BadgeEvaluatorCourseEventsTest {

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

    private final List<Object> published = new ArrayList<>();

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        organization = OrganizationContext.open(TestOrganization.ID);
        evaluator = new BadgeEvaluator(badges, awards, checks, badgeEvents, nodes, studentCourses);
        CourseEventSink sink = (courseCohortId, event, payload) -> {
            assertThat(courseCohortId).isEqualTo(course);
            assertThat(event).isEqualTo(CourseEventSink.BADGES_CHANGED);
            published.add(payload);
        };
        ReflectionTestUtils.setField(evaluator, "events", sink);
        when(awards.findBadgeIdsIncludingDeleted(course, student, TestOrganization.ID)).thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        organization.close();
    }

    @Test
    @DisplayName("al otorgar dos insignias avisa una sola vez, con el alumno que las ganó")
    void awardingBadgesNotifiesOnceWithTheStudent() {
        BadgeEntity first = badge(course, BadgeType.CROSS_CUTTING, BadgeCriterion.MIN_XP, 100);
        BadgeEntity second = badge(course, BadgeType.CROSS_CUTTING, BadgeCriterion.MIN_XP, 200);
        when(badges.findActiveForOrganization(TestOrganization.ID, course)).thenReturn(List.of(first, second));
        when(checks.hasMinXp(630L, 100)).thenReturn(true);
        when(checks.hasMinXp(630L, 200)).thenReturn(true);

        List<UUID> awarded = evaluator.awardXpThresholds(course, student, 630L);

        assertThat(awarded).hasSize(2);
        assertThat(published).containsExactly(new BadgesChanged("awarded", null, student));
    }

    @Test
    @DisplayName("si no se otorgó nada no avisa")
    void notifiesNothingWhenNothingIsAwarded() {
        BadgeEntity minXp = badge(course, BadgeType.CROSS_CUTTING, BadgeCriterion.MIN_XP, 1000);
        when(badges.findActiveForOrganization(TestOrganization.ID, course)).thenReturn(List.of(minXp));
        when(checks.hasMinXp(10L, 1000)).thenReturn(false);

        assertThat(evaluator.awardXpThresholds(course, student, 10L)).isEmpty();

        assertThat(published).isEmpty();
    }
}
