package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.DailyActivityEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.DailyActivityRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU-73, T-73.1: registro de los días con actividad. Cubre la derivación
 * del día en la zona de los alumnos (reloj fijo), la idempotencia por
 * (estudiante, cohorte, día), los dos ganchos (nodo superado y lectura
 * obligatoria) y la baja lógica (RF-NFR-01). Registrar nunca altera XP,
 * completados ni lecturas (CA5).
 *
 * Qué NO se probó:
 * - Concurrencia real de dos hilos registrando el mismo día (se cubre con
 *   el unique de base y el catch de DataIntegrityViolationException).
 * - Interacción con T-73.2 (StreakService), que no forma parte de este fix.
 * - Reactivación sobre PostgreSQL con el índice parcial; se valida en H2
 *   mediante la columna calculada active_day.
 */
@SpringBootTest
class ActivityDayServiceTest {

    /** Mediodía de Argentina en un día fijo. */
    private static final Instant NOON = Instant.parse("2026-10-15T15:00:00Z");

    /** 23:59 de Argentina del día anterior. */
    private static final Instant BEFORE_MIDNIGHT = Instant.parse("2026-10-15T02:59:59Z");

    /** 00:00 de Argentina. */
    private static final Instant MIDNIGHT = Instant.parse("2026-10-15T03:00:00Z");

    @Autowired
    private DailyActivityRepository activities;

    @Autowired
    private DailyActivityWriter writer;

    @Autowired
    private StreakService streaks;

    @Autowired
    private GraphService graphService;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private ContentReadingRepository contentReadings;

    @Autowired
    private XpMovementRepository movements;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private ActivityDayService fixedDays() {
        return new ActivityDayService(activities, writer, streaks, Clock.fixed(NOON, ZoneOffset.UTC));
    }

    @BeforeEach
    void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    @Test
    void registersTheDayOfTheActivity() {
        fixedDays().registerNow(student, course);

        assertTrue(activities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course,
                LocalDate.of(2026, 10, 15)));
    }

    @Test
    void twoActivitiesOnTheSameDayLeaveASingleRow() {
        ActivityDayService days = fixedDays();
        days.registerNow(student, course);
        days.registerNow(student, course);

        assertEquals(1, myDays());
    }

    @Test
    void aRaceOnTheSameDaySurfacesTheDuplicate() {
        fixedDays().registerNow(student, course);

        assertThrows(DataIntegrityViolationException.class,
                () -> writer.save(student, course, LocalDate.of(2026, 10, 15)));
        assertEquals(1, myDays());
    }

    @Test
    void theDayChangesAtMidnightInArgentina() {
        ActivityDayService days = new ActivityDayService(activities, writer, streaks,
                Clock.fixed(BEFORE_MIDNIGHT, ZoneOffset.UTC));
        days.registerNow(student, course);
        ActivityDayService after = new ActivityDayService(activities, writer, streaks,
                Clock.fixed(MIDNIGHT, ZoneOffset.UTC));
        after.registerNow(student, course);

        assertTrue(activities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course,
                LocalDate.of(2026, 10, 14)));
        assertTrue(activities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course,
                LocalDate.of(2026, 10, 15)));
        assertEquals(2, myDays());
    }

    @Test
    void completingANodeRegistersTheDayWithoutChangingAnythingElse() {
        UUID challengeId = UUID.randomUUID();
        SectionResponse section = graphService.createSection(course, new SectionRequest("Intro", 1));
        UUID nodeId = graphService.createNode(section.id(),
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"n1",1,challengeId,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();

        long movementsBefore = movements.count();
        progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, challengeId, 250, false, true));

        assertTrue(activities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course,
                LocalDate.now(com.utn.tpi.roadmap.common.time.StudentZone.ID)));
        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, nodeId));
        assertEquals(250, studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow()
                .getTotalXp());
        assertEquals(1, movements.count() - movementsBefore);
    }

    @Test
    void activityDoesNotSurviveRollbackOfCompletion() {
        UUID challengeId = UUID.randomUUID();
        SectionResponse section = graphService.createSection(course, new SectionRequest("Rollback", 1));
        UUID nodeId = graphService.createNode(section.id(),
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "rollback", 1, challengeId, false,
                        LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null, null)).id();
        UUID eventId = UUID.randomUUID();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            progressService.recordResult(eventId,
                    new ChallengeResult(course, student, challengeId, 250, false, true));
            throw new IllegalStateException("fallo después de registrar la actividad");
        }));

        assertFalse(activities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course,
                LocalDate.now(com.utn.tpi.roadmap.common.time.StudentZone.ID)));
        assertEquals(0, storedMax());
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, nodeId));
        assertFalse(movements.existsByEventId(eventId));
        assertEquals(0, studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow()
                .getTotalXp());
    }

    @Test
    void onlyAMandatoryReadingCountsAsActivity() {
        SectionResponse section = graphService.createSection(course, new SectionRequest("Intro", 1));
        UUID mandatory = contentNode(section.id(), "c-mandatory", true);
        UUID optional = contentNode(section.id(), "c-optional", false);

        progressService.markAsRead(optional, student);
        assertEquals(0, myDays());
        assertEquals(new StreakService.StreakView(0, 0), streaks.view(student, course));

        progressService.markAsRead(mandatory, student);

        assertEquals(1, myDays());
        assertEquals(new StreakService.StreakView(1, 1), streaks.view(student, course));
        assertTrue(contentReadings.findByStudentIdAndNodeId(student, mandatory).isPresent());
        assertTrue(contentReadings.findByStudentIdAndNodeId(student, optional).isPresent());
    }

    @Test
    void readingTwiceKeepsASingleActivityDay() {
        SectionResponse section = graphService.createSection(course, new SectionRequest("Intro", 1));
        UUID node = contentNode(section.id(), "c-twice", true);

        progressService.markAsRead(node, student);
        progressService.markAsRead(node, student);

        assertEquals(1, myDays());
        assertEquals(new StreakService.StreakView(1, 1), streaks.view(student, course));
    }

    @Test
    void daysOfAnotherStudentDoNotMix() {
        UUID other = UUID.randomUUID();
        fixedDays().registerNow(student, course);
        fixedDays().registerNow(other, course);

        assertEquals(1, myDays());
        assertEquals(1, activities.findByStudentIdAndCourseCohortIdOrderByActivityDayAsc(other, course).size());
    }

    @Test
    void aNewActivityIsNotDeleted() {
        fixedDays().registerNow(student, course);

        DailyActivityEntity activity = activities.findByStudentIdAndCourseCohortIdOrderByActivityDayAsc(student, course).get(0);
        assertNull(activity.getDeletedAt());
    }

    @Test
    void softDeletedDayIsIgnoredByFindBy() {
        fixedDays().registerNow(student, course);
        markRegisteredDayDeleted();

        List<DailyActivityEntity> found = activities.findByStudentIdAndCourseCohortId(student, course);

        assertTrue(found.isEmpty());
    }

    @Test
    void softDeletedDayIsIgnoredByExists() {
        fixedDays().registerNow(student, course);
        markRegisteredDayDeleted();

        assertFalse(activities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course,
                LocalDate.of(2026, 10, 15)));
    }

    @Test
    void softDeletedDayIsReactivatedInPlaceWhenReRegistered() {
        LocalDate day = LocalDate.of(2026, 10, 15);
        fixedDays().registerNow(student, course);
        UUID originalId = activities.findByStudentIdAndCourseCohortIdOrderByActivityDayAsc(student, course)
                .get(0).getId();
        markRegisteredDayDeleted();

        fixedDays().registerNow(student, course);

        DailyActivityEntity activity = activities.findIncludingDeleted(student, course, day).orElseThrow();
        assertEquals(originalId, activity.getId());
        assertNull(activity.getDeletedAt());
        assertEquals(1L, activities.countIncludingDeleted(student, course, day));
        assertEquals(1, myDays());
    }

    @Test
    void findIncludingDeletedReturnsTheSoftDeletedRow() {
        LocalDate day = LocalDate.of(2026, 10, 15);
        fixedDays().registerNow(student, course);
        UUID originalId = activities.findByStudentIdAndCourseCohortIdOrderByActivityDayAsc(student, course)
                .get(0).getId();
        markRegisteredDayDeleted();

        DailyActivityEntity found = activities.findIncludingDeleted(student, course, day).orElseThrow();

        assertEquals(originalId, found.getId());
        assertNotNull(found.getDeletedAt());
    }

    @Test
    void findByOrdersDaysAscending() {
        LocalDate first = LocalDate.of(2026, 10, 13);
        LocalDate second = LocalDate.of(2026, 10, 15);
        saveDay(second);
        saveDay(first);

        List<DailyActivityEntity> found = activities.findByStudentIdAndCourseCohortIdOrderByActivityDayAsc(student, course);

        assertEquals(2, found.size());
        assertEquals(first, found.get(0).getActivityDay());
        assertEquals(second, found.get(1).getActivityDay());
    }

    @Test
    void existsDistinguishesDifferentDays() {
        saveDay(LocalDate.of(2026, 10, 15));

        assertTrue(activities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course,
                LocalDate.of(2026, 10, 15)));
        assertFalse(activities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course,
                LocalDate.of(2026, 10, 16)));
    }

    /**
     * Marca como borrada lógicamente la única fila registrada en el test.
     */
    private void markRegisteredDayDeleted() {
        DailyActivityEntity activity = activities.findByStudentIdAndCourseCohortIdOrderByActivityDayAsc(student, course).get(0);
        activity.softDelete();
        activities.save(activity);
    }

    /**
     * Persiste un día de actividad directamente para forzar días distintos.
     * @param day día calendario a registrar
     */
    private void saveDay(LocalDate day) {
        activities.save(DailyActivityEntity.builder()
                .studentId(student)
                .courseCohortId(course)
                .activityDay(day)
                .build());
    }

    @Test
    void registeringADayUpdatesMaxStreakCache() {
        fixedDays().registerNow(student, course);

        assertEquals(1, storedMax());
    }

    @Test
    void duplicateRegistrationKeepsMaxStreakCacheConsistent() {
        ActivityDayService days = fixedDays();
        days.registerNow(student, course);
        days.registerNow(student, course);

        assertEquals(1, myDays());
        assertEquals(1, storedMax());
    }

    /**
     * Días registrados para el alumno y la cohorte de este test.
     * @return cantidad de filas propias (aislado de otros tests)
     */
    private int myDays() {
        return activities.findByStudentIdAndCourseCohortIdOrderByActivityDayAsc(student, course).size();
    }

    /**
     * Máxima racha guardada para el alumno en la cohorte de este test.
     * @return máxima persistida
     */
    private int storedMax() {
        return studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow()
                .getMaxStreak();
    }

    /**
     * Nodo de contenido para leer.
     * @param sectionId sección
     * @param name nombre único del nodo
     * @param mandatory si es de lectura obligatoria
     * @return el nodo creado
     */
    private UUID contentNode(UUID sectionId, String name, boolean mandatory) {
        return graphService.createNode(sectionId,
                new NodeRequest(NodeType.CONTENT,name,1,null,mandatory,null,null,null,null,
                        "https://example.com/guia", com.utn.tpi.roadmap.models.ResourceType.PDF,
                        null,null,null,null,null,null,null,null,null,null,null,null, null)).id();
    }
}
