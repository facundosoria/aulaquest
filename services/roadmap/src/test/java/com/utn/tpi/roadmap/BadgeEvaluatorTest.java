package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.accounting.InMemoryLostLivesClient;
import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;
import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.CourseBadgeExclusionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.CourseBadgeExclusionRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.BadgeEvaluator;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * HU-21, T-21.1: el resultado del Motor otorga las insignias que el alumno
 * cumple, una sola vez, y deja {@code BADGE_AWARDED} en el outbox. Se invoca
 * {@link ProgressService} directo, sin broker. La base es compartida: todo se
 * verifica por la cohorte, el alumno y las insignias propias de cada caso.
 */
@SpringBootTest
class BadgeEvaluatorTest {

    @Autowired
    private GraphService graphService;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private BadgeEvaluator badgeEvaluator;

    @Autowired
    private InMemoryLostLivesClient accounting;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private BadgeRepository badges;

    @Autowired
    private CourseBadgeExclusionRepository exclusions;

    @Autowired
    private BadgeAwardRepository awards;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private ParCatalogClient parCatalog;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private SectionResponse section;

    @BeforeEach
    void setUp() {
        accounting.reset();
        lenient().when(parCatalog.levelCurve())
                .thenReturn(List.of(new ParLevel(1, 0), new ParLevel(2, 500), new ParLevel(3, 1000)));
        section = graphService.createSection(course, new SectionRequest("Intro", 1));
    }

    /** Ejemplo de la ficha: con 480 XP, un desafío de 30 XP otorga la de 500. */
    @Test
    void minXpBadgeIsAwardedWhenTheResultReachesTheThreshold() {
        enroll(480);
        UUID badge = badge(BadgeCriterion.MIN_XP, 500, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertTrue(owns(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    /** Una insignia del sistema que el profesor apagó en este curso no se otorga, aunque se cumpla. */
    @Test
    void systemBadgeHiddenInTheCourseIsNotAwarded() {
        enroll(480);
        BadgeEntity system = badges.saveAndFlush(newSystemBadge(510));
        try {
            exclusions.saveAndFlush(CourseBadgeExclusionEntity.builder()
                    .courseCohortId(course).badgeId(system.getId()).createdAt(Instant.now()).build());

            record(UUID.randomUUID(), newNode(1, false), 30, true);

            assertFalse(owns(system.getId()));
        } finally {
            retire(system);
        }
    }

    /** Control del anterior: la misma insignia del sistema, sin apagar, sí se otorga. */
    @Test
    void systemBadgeNotHiddenIsAwarded() {
        enroll(480);
        BadgeEntity system = badges.saveAndFlush(newSystemBadge(510));
        try {
            record(UUID.randomUUID(), newNode(1, false), 30, true);

            assertTrue(owns(system.getId()));
        } finally {
            retire(system);
        }
    }

    @Test
    void minXpBadgeIsNotAwardedBelowTheThreshold() {
        enroll(400);
        UUID badge = badge(BadgeCriterion.MIN_XP, 500, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertFalse(owns(badge));
        assertEquals(0, badgeAwardedEvents(badge));
    }

    /** CA1 y replay: el mismo cierre reenviado no otorga otra vez. */
    @Test
    void replayingTheSameResultDoesNotAwardTwice() {
        enroll(480);
        UUID badge = badge(BadgeCriterion.MIN_XP, 500, null);
        UUID node = newNode(1, false);
        UUID eventId = UUID.randomUUID();

        record(eventId, node, 30, true);
        record(eventId, node, 30, true);

        assertEquals(1, awardsOf(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    /** Un resultado posterior, distinto, tampoco la vuelve a otorgar. */
    @Test
    void laterResultsDoNotAwardTheSameBadgeAgain() {
        enroll(480);
        UUID badge = badge(BadgeCriterion.MIN_XP, 500, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);
        record(UUID.randomUUID(), newNode(2, false), 30, true);

        assertEquals(1, awardsOf(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    /** Una baja lógica del otorgamiento no habilita uno nuevo (el unique la cuenta). */
    @Test
    void softDeletedAwardIsNotGrantedAgain() {
        enroll(480);
        UUID badge = badge(BadgeCriterion.MIN_XP, 500, null);
        BadgeAwardEntity previous = awards.saveAndFlush(BadgeAwardEntity.builder()
                .courseCohortId(course).studentId(student).badgeId(badge).awardedAt(Instant.now()).build());
        previous.softDelete();
        awards.saveAndFlush(previous);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertEquals(0, badgeAwardedEvents(badge));
    }

    /** Insignia dedicada del tutorial del IDE (V115). */
    private static final UUID TUTORIAL_BADGE = UUID.fromString("b0d6e000-0000-4000-8000-000000000016");
    /** "Primeros pasos": la generica de cualquier primer nodo obligatorio (V17). */
    private static final UUID FIRST_STEPS_BADGE = UUID.fromString("b0d6e000-0000-4000-8000-000000000005");

    @Test
    void ideTutorialClosureAwardsItsOwnBadgeAndNoGenericOne() {
        enroll(0);

        recordTutorial(UUID.randomUUID(), newNode(1, true), true);

        assertTrue(owns(TUTORIAL_BADGE));
        assertEquals(1, badgeAwardedEvents(TUTORIAL_BADGE));
        assertFalse(owns(FIRST_STEPS_BADGE));
        assertEquals(0L, jdbc.queryForObject("SELECT total_xp FROM student_course WHERE student_id = ? "
                + "AND course_cohort_id = ?", Long.class, student, course));
    }

    @Test
    void ideTutorialBadgeIsAwardedOnlyOncePerStudentAndCourse() {
        enroll(0);

        recordTutorial(UUID.randomUUID(), newNode(1, true), true);
        recordTutorial(UUID.randomUUID(), newNode(2, true), true);

        assertEquals(1, awardsOf(TUTORIAL_BADGE));
        assertEquals(1, badgeAwardedEvents(TUTORIAL_BADGE));
    }

    @Test
    void failedIdeTutorialDoesNotAwardTheBadge() {
        enroll(0);

        recordTutorial(UUID.randomUUID(), newNode(1, true), false);

        assertFalse(owns(TUTORIAL_BADGE));
    }

    @Test
    void ideTutorialBadgeHiddenInTheCourseIsNotAwarded() {
        enroll(0);
        exclusions.saveAndFlush(CourseBadgeExclusionEntity.builder()
                .courseCohortId(course).badgeId(TUTORIAL_BADGE).createdAt(Instant.now()).build());

        recordTutorial(UUID.randomUUID(), newNode(1, true), true);

        assertFalse(owns(TUTORIAL_BADGE));
    }

    @Test
    void aNormalNodeNeverAwardsTheTutorialBadgeAndKeepsItsGenericOnes() {
        enroll(0);

        record(UUID.randomUUID(), newNode(1, true), 10, true);

        assertFalse(owns(TUTORIAL_BADGE));
        assertTrue(owns(FIRST_STEPS_BADGE));
    }

    @Test
    void specificMandatoryNodeBadgeIsAwardedWhenThatNodeIsPassed() {
        enroll(0);
        UUID target = newNode(1, true);
        UUID other = newNode(2, true);
        UUID badge = badge(BadgeCriterion.SPECIFIC_MANDATORY_NODE, null, target);

        record(UUID.randomUUID(), other, 10, true);
        assertFalse(owns(badge));

        record(UUID.randomUUID(), target, 10, true);
        assertTrue(owns(badge));
    }

    @Test
    void nodeBadgeCreatedAfterCompletionIsNotAwardedByALaterResult() {
        enroll(0);
        UUID target = newNode(1, true);
        UUID later = newNode(2, true);

        record(UUID.randomUUID(), target, 10, true);
        UUID badge = badge(BadgeCriterion.SPECIFIC_MANDATORY_NODE, null, target);
        record(UUID.randomUUID(), later, 10, true);

        assertFalse(owns(badge));
        assertEquals(0, badgeAwardedEvents(badge));
    }

    /** "Primeros pasos": SPECIFIC_MANDATORY_NODE sin nodo se gana con cualquier obligatorio. */
    @Test
    void mandatoryNodeBadgeWithoutNodeIsAwardedForAnyMandatoryNode() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.SPECIFIC_MANDATORY_NODE, null, null);

        record(UUID.randomUUID(), newNode(1, false), 10, true);
        assertFalse(owns(badge));

        record(UUID.randomUUID(), newNode(2, true), 10, true);
        assertTrue(owns(badge));
    }

    /** La insignia por nodo del profesor, sin criterio, se gana al superar su nodo. */
    @Test
    void perNodeBadgeWithoutCriterionIsAwardedWhenItsNodeIsPassed() {
        enroll(0);
        UUID target = newNode(1, false);
        UUID other = newNode(2, false);
        BadgeEntity perNode = newBadge(course, null, null, target);
        perNode.setType(BadgeType.PER_NODE);
        UUID badge = badges.saveAndFlush(perNode).getId();

        record(UUID.randomUUID(), other, 10, true);
        assertFalse(owns(badge));

        record(UUID.randomUUID(), target, 10, true);
        assertTrue(owns(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    /** Una transversal sin criterio no tiene regla: no se otorga. */
    @Test
    void crossCuttingBadgeWithoutCriterionIsNeverAwarded() {
        enroll(480);
        UUID badge = badge(null, null, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertFalse(owns(badge));
    }

    @Test
    void optionalNodeBadgeIsAwardedOnlyForAnOptionalNode() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.OPTIONAL_NODE_COMPLETED, null, null);

        record(UUID.randomUUID(), newNode(1, true), 10, true);
        assertFalse(owns(badge));

        record(UUID.randomUUID(), newNode(2, false), 10, true);
        assertTrue(owns(badge));
    }

    /** Un intento desaprobado no supera el nodo, así que no cuenta como opcional completado. */
    @Test
    void failedAttemptOnAnOptionalNodeDoesNotAward() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.OPTIONAL_NODE_COMPLETED, null, null);

        record(UUID.randomUUID(), newNode(1, false), 0, false);

        assertFalse(owns(badge));
    }

    @Test
    void levelBadgeIsAwardedWhenTheCurveIsReached() {
        enroll(480);
        UUID level2 = badge(BadgeCriterion.LEVEL_REACHED, 2, null);
        UUID level3 = badge(BadgeCriterion.LEVEL_REACHED, 3, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertTrue(owns(level2));
        assertFalse(owns(level3));
    }

    /** Sin Backoffice, el XP se guarda igual y la insignia de nivel queda para otro resultado. */
    @Test
    void levelBadgeWaitsWhenBackofficeIsDownAndTheResultIsStillRecorded() {
        when(parCatalog.levelCurve()).thenThrow(new ParUnavailableException(new IllegalStateException("caído")));
        enroll(480);
        UUID badge = badge(BadgeCriterion.LEVEL_REACHED, 2, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertFalse(owns(badge));
        assertEquals(510, studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow()
                .getTotalXp());
    }

    /** Los criterios que todavía no tienen datos en Roadmap nunca se otorgan. */
    @Test
    void criteriaWithoutDataAreNeverAwarded() {
        enroll(480);
        UUID noLivesLost = badge(BadgeCriterion.SECTION_NO_LIVES_LOST, null, null);
        UUID noRetries = badge(BadgeCriterion.NODE_NO_RETRIES, null, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertFalse(owns(noLivesLost));
        assertFalse(owns(noRetries));
    }

    /** T-30.4: NODE_NO_RETRIES se gana al aprobar en el primer intento. */
    @Test
    void nodeNoRetriesIsAwardedOnTheFirstPassedAttempt() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.NODE_NO_RETRIES, null, null);

        recordWithAttempt(UUID.randomUUID(), newNode(1, false), 10, true, 1);

        assertTrue(owns(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    @Test
    void nodeNoRetriesIsNotAwardedOnARetry() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.NODE_NO_RETRIES, null, null);

        recordWithAttempt(UUID.randomUUID(), newNode(1, false), 10, true, 2);

        assertFalse(owns(badge));
    }

    @Test
    void nodeNoRetriesIsNotAwardedWhenTheFirstAttemptFails() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.NODE_NO_RETRIES, null, null);

        recordWithAttempt(UUID.randomUUID(), newNode(1, false), 0, false, 1);

        assertFalse(owns(badge));
    }

    /** T-30.3: una sección completa sin vidas perdidas en el curso. */
    @Test
    void sectionNoLivesLostIsAwardedWhenTheSectionIsCompleteAndNoLivesWereLost() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.SECTION_NO_LIVES_LOST, null, null);
        UUID first = newNode(1, false);
        UUID second = newNode(2, false);
        accounting.register(course, student, 0);

        record(UUID.randomUUID(), first, 10, true);
        assertFalse(owns(badge));
        record(UUID.randomUUID(), second, 10, true);

        assertTrue(owns(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    @Test
    void sectionNoLivesLostIsNotAwardedWithLostLives() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.SECTION_NO_LIVES_LOST, null, null);
        UUID first = newNode(1, false);
        UUID second = newNode(2, false);
        accounting.register(course, student, 1);

        record(UUID.randomUUID(), first, 10, true);
        record(UUID.randomUUID(), second, 10, true);

        assertFalse(owns(badge));
    }

    @Test
    void sectionNoLivesLostIsNotAwardedWithAnUnfinishedSection() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.SECTION_NO_LIVES_LOST, null, null);
        UUID first = newNode(1, false);
        newNode(2, false);
        accounting.register(course, student, 0);

        record(UUID.randomUUID(), first, 10, true);

        assertFalse(owns(badge));
    }

    /** Sin dato de Accounting el criterio queda neutro y no traba el resultado. */
    @Test
    void sectionNoLivesLostWaitsWhenAccountingIsDown() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.SECTION_NO_LIVES_LOST, null, null);
        UUID first = newNode(1, false);
        UUID second = newNode(2, false);
        accounting.setUnavailable(true);

        record(UUID.randomUUID(), first, 10, true);
        record(UUID.randomUUID(), second, 10, true);

        assertFalse(owns(badge));
        assertEquals(20, studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow()
                .getTotalXp());
    }

    /** T-30.5: LIFE_RECOVERED solo la otorga el evento del ledger, una vez. */
    @Test
    void lifeRecoveredIsAwardedOnceForAnEnrolledStudent() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.LIFE_RECOVERED, null, null);
        UUID other = badge(BadgeCriterion.MIN_XP, 0, null);

        badgeEvaluator.awardLifeRecovered(course, student);
        badgeEvaluator.awardLifeRecovered(course, student);

        assertTrue(owns(badge));
        assertFalse(owns(other));
        assertEquals(1, awardsOf(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    @Test
    void lifeRecoveredIsNotAwardedWithoutEnrollment() {
        UUID badge = badge(BadgeCriterion.LIFE_RECOVERED, null, null);

        badgeEvaluator.awardLifeRecovered(course, UUID.randomUUID());

        assertFalse(owns(badge));
    }

    /** T-21.6, "Zona de élite": con 10 inscriptos, el primero del ranking está en P90. */
    @Test
    void eliteZoneIsAwardedToTheTopDecileOfTheRanking() {
        enrollOthers(9, 100);
        enroll(1000);
        UUID badge = badge(BadgeCriterion.ZONE_P90, null, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertTrue(owns(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    @Test
    void eliteZoneIsNotAwardedOutsideTheTopDecile() {
        enrollOthers(9, 1000);
        enroll(100);
        UUID badge = badge(BadgeCriterion.ZONE_P90, null, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertFalse(owns(badge));
    }

    /** RF-RNK-09: con menos de 10 inscriptos no hay zonas, ni siquiera para el primero. */
    @Test
    void eliteZoneIsNotAwardedWithoutTheMinimumEnrolled() {
        enrollOthers(8, 100);
        enroll(1000);
        UUID badge = badge(BadgeCriterion.ZONE_P90, null, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertFalse(owns(badge));
    }

    @Test
    void eliteZoneIsAwardedOnlyOnceWhileTheStudentStaysInP90() {
        enrollOthers(9, 100);
        enroll(1000);
        UUID badge = badge(BadgeCriterion.ZONE_P90, null, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);
        record(UUID.randomUUID(), newNode(2, false), 30, true);

        assertEquals(1, awardsOf(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    /** Zona de élite con porcentaje propio: el primero de 10 inscriptos entra en el 5 % superior. */
    @Test
    void eliteZoneWithOwnPercentIsAwardedToTheFirst() {
        enrollOthers(9, 100);
        enroll(1000);
        UUID badge = badge(BadgeCriterion.ZONE_P90, 5, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertTrue(owns(badge));
    }

    /** Borde exacto: con 10 inscriptos y 10 % entra solo el primero; el segundo (percentil 90) no. */
    @Test
    void eliteZoneWithTenPercentDoesNotAwardThePlaceJustBelowTheCutoff() {
        enrollOthers(1, 5000);
        enrollOthers(8, 100);
        enroll(1000);
        UUID withPercent = badge(BadgeCriterion.ZONE_P90, 10, null);
        UUID zone = badge(BadgeCriterion.ZONE_P90, null, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertFalse(owns(withPercent));
        assertFalse(owns(zone));
    }

    /** Con 20 inscriptos y 10 % entran dos puestos, igual que la zona P90 de siempre. */
    @Test
    void eliteZoneWithTenPercentMatchesTheP90Zone() {
        enrollOthers(1, 5000);
        enrollOthers(18, 100);
        enroll(1000);
        UUID withPercent = badge(BadgeCriterion.ZONE_P90, 10, null);
        UUID zone = badge(BadgeCriterion.ZONE_P90, null, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertTrue(owns(withPercent));
        assertTrue(owns(zone));
    }

    /** El tercero de 20 queda fuera con 10 %, como en la zona P90. */
    @Test
    void eliteZoneWithTenPercentDoesNotAwardTheThirdOfTwenty() {
        enrollOthers(2, 5000);
        enrollOthers(17, 100);
        enroll(1000);
        UUID withPercent = badge(BadgeCriterion.ZONE_P90, 10, null);
        UUID zone = badge(BadgeCriterion.ZONE_P90, null, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertFalse(owns(withPercent));
        assertFalse(owns(zone));
    }

    /** El último de 10 no entra en el 50 % superior. */
    @Test
    void eliteZoneWithOwnPercentIsNotAwardedToTheLast() {
        enrollOthers(9, 1000);
        enroll(100);
        UUID badge = badge(BadgeCriterion.ZONE_P90, 50, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertFalse(owns(badge));
    }

    /** Con menos de 10 inscriptos tampoco se premia un porcentaje propio. */
    @Test
    void eliteZoneWithOwnPercentNeedsTheMinimumEnrolled() {
        enrollOthers(8, 100);
        enroll(1000);
        UUID badge = badge(BadgeCriterion.ZONE_P90, 50, null);

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertFalse(owns(badge));
    }

    /** T-21.3, "Pionero": el primero de la cohorte en superar un nodo. */
    @Test
    void firstStudentOfTheCohortToPassANodeIsAwarded() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.FIRST_ON_NODE, null, null);

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertTrue(owns(badge));
    }

    @Test
    void studentWhoPassesANodeAfterAnotherIsNotAwarded() {
        UUID other = UUID.randomUUID();
        enroll(other, 0);
        enroll(0);
        UUID badge = badge(BadgeCriterion.FIRST_ON_NODE, null, null);
        UUID node = newNode(1, false);

        recordAs(other, UUID.randomUUID(), node, 10, true);
        record(UUID.randomUUID(), node, 10, true);

        assertFalse(owns(badge));
    }

    /** Cuenta {@code completed_at}, no el orden en que llegan los eventos. */
    @Test
    void firstIsDecidedByCompletedAtAndNotByArrival() {
        UUID other = UUID.randomUUID();
        enroll(other, 0);
        enroll(0);
        UUID badge = badge(BadgeCriterion.FIRST_ON_NODE, null, null);
        UUID node = newNode(1, false);

        recordAs(other, UUID.randomUUID(), node, 10, true);
        completedAtOf(other, node, Instant.now().plus(1, ChronoUnit.HOURS));
        record(UUID.randomUUID(), node, 10, true);

        assertTrue(owns(badge));
    }

    /** T-21.3: todos los desafíos de la sección el mismo día calendario de Argentina. */
    @Test
    void sectionInOneDayIsAwardedWhenTheWholeSectionIsDoneTheSameDay() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.SECTION_IN_ONE_DAY, null, null);
        UUID first = newNode(1, false);
        UUID second = newNode(2, true);

        record(UUID.randomUUID(), first, 10, true);
        completedAt(first, startOfTodayInArgentina().plusSeconds(1));
        assertFalse(owns(badge));

        record(UUID.randomUUID(), second, 10, true);
        assertTrue(owns(badge));
    }

    /** El día anterior a las 23:59 de Argentina ya es otro día, aunque pasen minutos. */
    @Test
    void sectionInOneDayIsNotAwardedWhenItCrossesMidnightInArgentina() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.SECTION_IN_ONE_DAY, null, null);
        UUID first = newNode(1, false);
        UUID second = newNode(2, true);

        record(UUID.randomUUID(), first, 10, true);
        completedAt(first, startOfTodayInArgentina().minus(1, ChronoUnit.MINUTES));
        record(UUID.randomUUID(), second, 10, true);

        assertFalse(owns(badge));
    }

    @Test
    void sectionInOneDayNeedsEveryChallengeOfTheSection() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.SECTION_IN_ONE_DAY, null, null);
        UUID first = newNode(1, false);
        newNode(2, false);

        record(UUID.randomUUID(), first, 10, true);

        assertFalse(owns(badge));
    }

    /** El contenido, el examen y un desafío no disponible no cuentan para completar la sección. */
    @Test
    void sectionInOneDayIgnoresContentExamAndUnavailableNodes() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.SECTION_IN_ONE_DAY, null, null);
        UUID challenge = newNode(1, false);
        otherNode(NodeType.CONTENT, 2);
        otherNode(NodeType.EXAM, 3);
        UUID unavailable = newNode(4, false);
        graphService.updateAvailability(unavailable, false);

        record(UUID.randomUUID(), challenge, 10, true);

        assertTrue(owns(badge));
    }

    /** Una sección sin desafíos no se puede "completar": no otorga aunque no falte nada. */
    @Test
    void sectionWithoutChallengesDoesNotAward() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.SECTION_IN_ONE_DAY, null, null);
        SectionResponse onlyReading = graphService.createSection(course, new SectionRequest("Lectura", 2));
        graphService.createNode(onlyReading.id(), new NodeRequest(NodeType.CONTENT,"lectura",1,null,true,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null));
        UUID first = newNode(1, false);
        newNode(2, false);

        record(UUID.randomUUID(), first, 10, true);

        assertFalse(owns(badge));
    }

    /** Una lectura solo dispara premios de racha, nunca criterios académicos o de XP. */
    @Test
    void activityEvaluationAwardsOnlyStreakOnceWithOneOutboxEvent() {
        enroll(1000);
        UUID streak = badge(BadgeCriterion.MAX_STREAK, 7, null);
        UUID xp = badge(BadgeCriterion.MIN_XP, 1, null);
        activityDays(7);

        assertTrue(badgeEvaluator.awardActivityStreak(course, student).contains(streak));
        assertTrue(badgeEvaluator.awardActivityStreak(course, student).isEmpty());

        assertEquals(1, awardsOf(streak));
        assertEquals(1, badgeAwardedEvents(streak));
        assertFalse(owns(xp));
        assertEquals(0, badgeAwardedEvents(xp));
    }

    @Test
    void activityEvaluationDoesNotAwardBelowTheStreakThreshold() {
        enroll(0);
        UUID streak = badge(BadgeCriterion.MAX_STREAK, 7, null);
        activityDays(6);
        assertTrue(badgeEvaluator.awardActivityStreak(course, student).isEmpty());
        assertFalse(owns(streak));
    }

    @Test
    void activityEvaluationDoesNotAwardAnInactiveEnrollment() {
        enroll(0);
        UUID streak = badge(BadgeCriterion.MAX_STREAK, 7, null);
        activityDays(7);
        StudentCourseEntity enrollment = studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        enrollment.setActive(false);
        studentCourses.saveAndFlush(enrollment);
        assertTrue(badgeEvaluator.awardActivityStreak(course, student).isEmpty());
        assertFalse(owns(streak));
        assertEquals(0, badgeAwardedEvents(streak));
    }

    @Test
    void activityEvaluationDoesNotAwardWithoutEnrollment() {
        assertTrue(badgeEvaluator.awardActivityStreak(course, student).isEmpty());
    }

    /** HU-73, T-73.4: con la racha máxima alcanzada se otorga la insignia. */
    @Test
    void maxStreakBadgeIsAwardedWhenTheStreakReachesTheThreshold() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 7, null);
        activityDays(7);

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertTrue(owns(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    /** Un día menos que el umbral no alcanza. */
    @Test
    void maxStreakBadgeIsNotAwardedBelowTheThreshold() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 7, null);
        activityDays(6);

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertFalse(owns(badge));
        assertEquals(0, badgeAwardedEvents(badge));
    }

    /**
     * La comparación es contra la racha máxima del historial, no la vigente:
     * una racha ya cortada (terminada hace días) alcanza igual.
     */
    @Test
    void maxStreakBadgeUsesTheHistoricalMaxNotTheCurrentStreak() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 7, null);
        LocalDate today = LocalDate.now(StudentZone.ID);
        for (int i = 0; i < 7; i++) {
            activityOn(today.minusDays(30 + i));
        }

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertTrue(owns(badge));
    }

    /** El valor sale de la fila: con umbral 5, una racha de 5 alcanza. */
    @Test
    void maxStreakThresholdComesFromTheBadgeRow() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 5, null);
        activityDays(5);

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertTrue(owns(badge));
    }

    /** Replay y resultados posteriores: se otorga una sola vez. */
    @Test
    void maxStreakBadgeIsAwardedOnlyOnce() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 7, null);
        activityDays(7);

        record(UUID.randomUUID(), newNode(1, false), 10, true);
        record(UUID.randomUUID(), newNode(2, false), 10, true);

        assertEquals(1, awardsOf(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    /** Una racha de un día no alcanza un umbral mayor. */
    @Test
    void singleActivityDayDoesNotReachTheStreakThreshold() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 7, null);
        activityDays(1);

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertFalse(owns(badge));
    }

    /** Los días de otra cohorte no cuentan para la racha de esta. */
    @Test
    void streakDaysOfAnotherCohortDoNotCount() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 7, null);
        LocalDate today = LocalDate.now(StudentZone.ID);
        for (int i = 0; i < 7; i++) {
            activityOn(UUID.randomUUID(), today.minusDays(i));
        }

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertFalse(owns(badge));
    }

    /** Los días de otro alumno tampoco cuentan. */
    @Test
    void streakDaysOfAnotherStudentDoNotCount() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 7, null);
        LocalDate today = LocalDate.now(StudentZone.ID);
        for (int i = 0; i < 7; i++) {
            insertActivity(UUID.randomUUID(), course, today.minusDays(i));
        }

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertFalse(owns(badge));
    }

    /**
     * Sin valor en la fila no hay umbral que comparar: la insignia no se
     * otorga, igual que {@code MIN_XP} o {@code LEVEL_REACHED} sin valor.
     */
    @Test
    void maxStreakBadgeWithoutValueIsNeverAwarded() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, null, null);
        activityDays(30);

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertFalse(owns(badge));
        assertEquals(0, badgeAwardedEvents(badge));
    }

    /**
     * La racha son días <em>seguidos</em>: siete días con un hueco en el
     * medio son dos rachas de tres, no una de siete.
     */
    @Test
    void maxStreakCountsOnlyConsecutiveDays() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 4, null);
        LocalDate today = LocalDate.now(StudentZone.ID);
        // Tres días seguidos, un hueco, y otros tres: la máxima es 3.
        for (int i = 0; i < 3; i++) {
            activityOn(today.minusDays(i));
        }
        for (int i = 4; i < 7; i++) {
            activityOn(today.minusDays(i));
        }

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertFalse(owns(badge));
    }

    /**
     * El día del resultado cuenta: registrar el desafío es actividad, así que
     * al culminarlo el alumno ya tiene racha 1 y la insignia de umbral 1 se
     * otorga en el mismo momento.
     */
    @Test
    void maxStreakCountsTheDayOfTheResult() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 1, null);

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertTrue(owns(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    /**
     * El criterio no distingue el origen de la insignia: la del curso
     * (docente) se otorga con la misma racha que la del sistema.
     */
    @Test
    void maxStreakBadgeOfTheCourseIsAwardedLikeTheSystemOne() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 3, null);
        activityDays(3);

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertTrue(owns(badge));
        assertEquals(1, badgeAwardedEvents(badge));
    }

    /**
     * Umbral cero: cualquier racha (incluso la de cero días) lo cumple, así
     * que una insignia configurada en 0 se otorga de una. Queda asentado
     * para que el valor de la fila sea siempre un mínimo real.
     */
    @Test
    void maxStreakThresholdOfZeroIsAlwaysAwarded() {
        enroll(0);
        UUID badge = badge(BadgeCriterion.MAX_STREAK, 0, null);

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertTrue(owns(badge));
    }

    /**
     * La insignia de racha del sistema (30 días) la retiró la V79: ya no se otorga, aunque el
     * alumno tenga la racha. La racha ahora es un criterio que el profesor crea para su curso.
     */
    @Test
    void retiredSystemStreakBadgeIsNoLongerAwarded() {
        enroll(0);
        UUID retired = jdbc.queryForObject(
                "SELECT id FROM badge WHERE origin = 'SYSTEM' AND criterion = 'MAX_STREAK' "
                        + "AND criterion_value = 30",
                UUID.class);
        UUID own = badge(BadgeCriterion.MAX_STREAK, 30, null);
        activityDays(30);

        record(UUID.randomUUID(), newNode(1, false), 10, true);

        assertFalse(owns(retired));
        assertTrue(owns(own));
    }

    @Test
    void badgesOfAnotherCohortAreNotEvaluated() {
        enroll(480);
        BadgeEntity other = newBadge(UUID.randomUUID(), BadgeCriterion.MIN_XP, 100, null);
        UUID otherCourseBadge = badges.saveAndFlush(other).getId();

        record(UUID.randomUUID(), newNode(1, false), 30, true);

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM badge_award WHERE badge_id = ?",
                Integer.class, otherCourseBadge));
    }

    private void recordTutorial(UUID eventId, UUID nodeId, boolean passed) {
        UUID challengeId = nodes.findById(nodeId).orElseThrow().getChallengeId();
        progressService.recordResult(eventId, new ChallengeResult(course, student, challengeId, 0, false, passed,
                null, null, null, null, null, null, null, true));
    }

    private void record(UUID eventId, UUID nodeId, long xp, boolean passed) {
        recordAs(student, eventId, nodeId, xp, passed);
    }

    private void recordAs(UUID studentId, UUID eventId, UUID nodeId, long xp, boolean passed) {
        UUID challengeId = nodes.findById(nodeId).orElseThrow().getChallengeId();
        progressService.recordResult(eventId, new ChallengeResult(course, studentId, challengeId, xp, passed));
    }

    private void recordWithAttempt(UUID eventId, UUID nodeId, long xp, boolean passed, Integer attemptNumber) {
        UUID challengeId = nodes.findById(nodeId).orElseThrow().getChallengeId();
        progressService.recordResult(eventId, new ChallengeResult(course, student, challengeId, xp, false,
                passed, null, null, attemptNumber));
    }

    private UUID newNode(int sortOrder, boolean mandatory) {
        return graphService.createNode(section.id(), new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"nodo" + sortOrder,sortOrder,UUID.randomUUID(),mandatory,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
    }

    private void otherNode(NodeType type, int sortOrder) {
        Integer timeLimit = type == NodeType.EXAM ? 30 : null;
        graphService.createNode(section.id(), new NodeRequest(type,"otro" + sortOrder,sortOrder,null,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,timeLimit,null,null,null, null, null, null));
    }

    /** Fija la fecha de completado: {@code completed_at} se genera al insertar. */
    private static Instant startOfTodayInArgentina() {        ZoneId argentina = ZoneId.of("America/Argentina/Buenos_Aires");
        return LocalDate.now(argentina).atStartOfDay(argentina).toInstant();
    }

    private void completedAt(UUID nodeId, Instant at) {
        completedAtOf(student, nodeId, at);
    }

    private void completedAtOf(UUID studentId, UUID nodeId, Instant at) {
        jdbc.update("UPDATE completed_node SET completed_at = ? WHERE student_id = ? AND node_id = ?",
                OffsetDateTime.ofInstant(at, ZoneOffset.UTC), studentId, nodeId);
    }

    /** Siembra {@code amount} días consecutivos de actividad, terminando hoy. */
    private void activityDays(int amount) {
        LocalDate today = LocalDate.now(StudentZone.ID);
        for (int i = 0; i < amount; i++) {
            activityOn(today.minusDays(i));
        }
    }

    /** Siembra un día de actividad del alumno del test en su cohorte. */
    private void activityOn(LocalDate day) {
        insertActivity(student, course, day);
    }

    /** Siembra un día de actividad del alumno del test en otra cohorte. */
    private void activityOn(UUID otherCourse, LocalDate day) {
        insertActivity(student, otherCourse, day);
    }

    private void insertActivity(UUID studentId, UUID courseCohortId, LocalDate day) {
        jdbc.update("INSERT INTO daily_activity (id, student_id, course_cohort_id, activity_day, created_at, "
                + "organization_id) VALUES (?, ?, ?, ?, ?, ?)", UUID.randomUUID(), studentId, courseCohortId,
                java.sql.Date.valueOf(day), OffsetDateTime.now(ZoneOffset.UTC), TestOrganization.ID);
    }

    private void enroll(long totalXp) {
        enroll(student, totalXp);
    }

    private void enroll(UUID studentId, long totalXp) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(3);
        state.setTotalXp(totalXp);
        studentCourses.save(state);
    }

    private void enrollOthers(int amount, long totalXp) {
        for (int i = 0; i < amount; i++) {
            enroll(UUID.randomUUID(), totalXp);
        }
    }

    private UUID badge(BadgeCriterion criterion, Integer value, UUID nodeId) {
        return badges.saveAndFlush(newBadge(course, criterion, value, nodeId)).getId();
    }

    private static BadgeEntity newBadge(UUID courseCohortId, BadgeCriterion criterion, Integer value, UUID nodeId) {
        BadgeEntity badge = new BadgeEntity();
        badge.setOrigin(BadgeOrigin.TEACHER);
        badge.setCourseCohortId(courseCohortId);
        badge.setType(BadgeType.CROSS_CUTTING);
        badge.setName("Insignia-" + UUID.randomUUID());
        badge.setCriterion(criterion);
        badge.setCriterionValue(value);
        badge.setNodeId(nodeId);
        badge.setIconCode("generic_star");
        return badge;
    }

    /** Insignia del sistema (global) por XP; los tests la dan de baja para no afectar a los demás. */
    private static BadgeEntity newSystemBadge(int xp) {
        BadgeEntity badge = newBadge(null, BadgeCriterion.MIN_XP, xp, null);
        badge.setOrigin(BadgeOrigin.SYSTEM);
        return badge;
    }

    private void retire(BadgeEntity badge) {
        badge.softDelete();
        badges.saveAndFlush(badge);
    }

    private boolean owns(UUID badgeId) {
        return awardsOf(badgeId) > 0;
    }

    private int awardsOf(UUID badgeId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM badge_award WHERE badge_id = ? AND student_id = ? "
                + "AND course_cohort_id = ? AND deleted_at IS NULL", Integer.class, badgeId, student, course);
    }

    private int badgeAwardedEvents(UUID badgeId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE event_type = 'BADGE_AWARDED' "
                + "AND aggregate_id = ? AND course_cohort_id = ?", Integer.class, badgeId, course);
    }
}
