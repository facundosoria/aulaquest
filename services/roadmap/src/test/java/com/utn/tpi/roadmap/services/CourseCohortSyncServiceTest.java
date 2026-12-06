package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.InMemoryCourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.ParticipantsUnavailableException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Aplica sobre las tablas de Roadmap los eventos de ciclo de vida de
 * Courses/Tema-02 que consume {@code CoursesLifecycleEventListener}, y el
 * fallback pull de matrícula por lote (HU-48, T9).
 */
@SpringBootTest
class CourseCohortSyncServiceTest {

    /** Primer hecho de los escenarios de orden. */
    private static final Instant T1 = Instant.parse("2026-10-01T10:00:00Z");

    /** Hecho posterior a {@link #T1}. */
    private static final Instant T2 = Instant.parse("2026-10-01T11:00:00Z");

    /** Hecho posterior a {@link #T2}. */
    private static final Instant T3 = Instant.parse("2026-10-01T12:00:00Z");

    @Autowired
    private CourseCohortSyncService syncService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private RoadmapRepository roadmaps;

    /** Doble en memoria del lote de participantes (HU-48, T9). */
    @Autowired
    private InMemoryCourseParticipantsClient participants;

    @BeforeEach
    void resetStubs() {
        participants.reset();
    }

    /**
     * Sin fila previa, inscribe creando el estado del estudiante.
     */
    @Test
    void enrollCreatesRowWhenAbsent() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();

        syncService.enrollStudent(courseCohortId, studentId, Instant.now());

        Optional<StudentCourseEntity> row = studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId);
        assertTrue(row.isPresent());
        assertTrue(row.get().isActive());
    }

    /**
     * Con fila existente inactiva, la reactiva (idempotente).
     */
    @Test
    void enrollReactivatesExistingRow() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity existing = new StudentCourseEntity();
        existing.setCourseCohortId(courseCohortId);
        existing.setStudentId(studentId);
        existing.setActive(false);
        studentCourses.save(existing);

        syncService.enrollStudent(courseCohortId, studentId, Instant.now());

        assertTrue(studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId).orElseThrow().isActive());
    }

    /**
     * Desinscribe marcando inactivo, sin borrar la fila.
     */
    @Test
    void unenrollDeactivatesExistingRow() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);

        syncService.unenrollStudent(courseCohortId, studentId, T2);

        assertFalse(studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId).orElseThrow().isActive());
    }

    /**
     * Archiva el roadmap existente de la cohorte.
     */
    @Test
    void archiveMarksExistingRoadmapAsArchived() {
        UUID courseCohortId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setPrimary(true);
        roadmaps.save(roadmap);

        syncService.archiveCohort(courseCohortId);

        assertTrue(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseCohortId).orElseThrow().isArchived());
    }

    /**
     * HT-17: con varios roadmaps en la cohorte se archivan todos, no solo el
     * principal; los de otra cohorte no se tocan.
     */
    @Test
    void archiveMarksEveryRoadmapOfTheCohortAsArchived() {
        UUID courseCohortId = UUID.randomUUID();
        RoadmapEntity primary = roadmaps.save(roadmap(courseCohortId, true));
        RoadmapEntity secondary = roadmaps.save(roadmap(courseCohortId, false));
        RoadmapEntity otherCohort = roadmaps.save(roadmap(UUID.randomUUID(), true));

        syncService.archiveCohort(courseCohortId);

        assertTrue(roadmaps.findById(primary.getId()).orElseThrow().isArchived());
        assertTrue(roadmaps.findById(secondary.getId()).orElseThrow().isArchived());
        assertFalse(roadmaps.findById(otherCohort.getId()).orElseThrow().isArchived());
    }

    /**
     * Sin roadmap previo, el archivado no hace nada (idempotente).
     */
    @Test
    void archiveWithoutRoadmapIsNoop() {
        UUID courseCohortId = UUID.randomUUID();

        syncService.archiveCohort(courseCohortId);

        assertTrue(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseCohortId).isEmpty());
    }

    /**
     * HU-48 (T9): el fallback pull matricula por lote a los alumnos validados
     * que Courses reporta, aunque ningún evento los haya traído.
     */
    @Test
    void pullEnrollsValidatedParticipants() {
        UUID courseCohortId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        participants.setValidatedStudents(courseCohortId, Set.of(first, second));

        Set<UUID> pulled = syncService.pullCohortEnrollments(courseCohortId, first);

        assertThat(pulled).containsExactlyInAnyOrder(first, second);
        assertTrue(activeRow(courseCohortId, first));
        assertTrue(activeRow(courseCohortId, second));
    }

    /**
     * HU-48 (T9): el fallback pull es idempotente y reactiva una fila dada de baja
     * si Courses la sigue reportando validada.
     */
    @Test
    void pullReactivatesAndIsIdempotent() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);
        syncService.unenrollStudent(courseCohortId, studentId, T2);
        assertFalse(activeRow(courseCohortId, studentId));
        participants.setValidatedStudents(courseCohortId, Set.of(studentId));

        syncService.pullCohortEnrollments(courseCohortId, studentId);
        syncService.pullCohortEnrollments(courseCohortId, studentId);

        assertTrue(activeRow(courseCohortId, studentId));
        assertThat(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(courseCohortId))
                .hasSize(1);
    }

    /**
     * Auditoría 2026-10-28: esperar a Courses con una transacción abierta retiene
     * una conexión de la base por cada request lenta.
     */
    @Test
    void pullDoesNotOpenATransactionWhileReadingCourses() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        participants.setValidatedStudents(courseCohortId, Set.of(studentId));
        AtomicBoolean transactionDuringRead = new AtomicBoolean(true);
        participants.onRead(() -> transactionDuringRead.set(
                TransactionSynchronizationManager.isActualTransactionActive()));

        syncService.pullCohortEnrollments(courseCohortId, studentId);

        assertFalse(transactionDuringRead.get());
        assertTrue(activeRow(courseCohortId, studentId));
    }

    /**
     * Si Courses falla no se escribe nada: una lectura fallida nunca cambia matrículas.
     */
    @Test
    void pullWritesNothingWhenCoursesFails() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        participants.setValidatedStudents(courseCohortId, Set.of(studentId));
        participants.setUnavailable(true);

        assertThrows(ParticipantsUnavailableException.class,
                () -> syncService.pullCohortEnrollments(courseCohortId, studentId));

        assertTrue(studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId).isEmpty());
    }

    /**
     * Con la foto vigente, una baja posterior no se pisa: el segundo pull no
     * vuelve a escribir lo que leyó el primero.
     */
    @Test
    void pullWithinTheSnapshotDoesNotReactivateAnUnenrolledStudent() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        participants.setValidatedStudents(courseCohortId, Set.of(studentId));
        syncService.pullCohortEnrollments(courseCohortId, studentId);
        syncService.unenrollStudent(courseCohortId, studentId, Instant.now());

        syncService.pullCohortEnrollments(courseCohortId, studentId);

        assertFalse(activeRow(courseCohortId, studentId));
    }

    /**
     * Una reinscripción crea otra matrícula con otra clave Kafka: la baja de la
     * anterior puede llegar después del alta nueva y no debe dejarlo inactivo.
     */
    @Test
    void aLateUnenrollmentDoesNotUndoANewerEnrollment() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);
        syncService.enrollStudent(courseCohortId, studentId, T3);

        syncService.unenrollStudent(courseCohortId, studentId, T2);

        assertTrue(activeRow(courseCohortId, studentId));
    }

    /** Repetir un alta vieja no reactiva a quien se dio de baja después. */
    @Test
    void aReplayedEnrollmentDoesNotReactivateAnUnenrolledStudent() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);
        syncService.unenrollStudent(courseCohortId, studentId, T2);

        syncService.enrollStudent(courseCohortId, studentId, T1);

        assertFalse(activeRow(courseCohortId, studentId));
    }

    /** Un alta posterior a la baja sigue reactivando: es una reinscripción real. */
    @Test
    void aNewerEnrollmentReactivatesAfterTheUnenrollment() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);
        syncService.unenrollStudent(courseCohortId, studentId, T2);

        syncService.enrollStudent(courseCohortId, studentId, T3);

        assertTrue(activeRow(courseCohortId, studentId));
    }

    /** El mismo evento entregado dos veces deja el mismo estado. */
    @Test
    void aDuplicatedEventHasNoFurtherEffect() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);
        syncService.unenrollStudent(courseCohortId, studentId, T2);

        syncService.unenrollStudent(courseCohortId, studentId, T2);

        assertFalse(activeRow(courseCohortId, studentId));
    }

    /**
     * El outbox de Courses puede publicar una baja antes que su alta: si la
     * primera falla, se reintenta más tarde y el relay sigue con la siguiente.
     */
    @Test
    void anEnrollmentOlderThanAnUnenrollmentWithoutRowStaysInactive() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.unenrollStudent(courseCohortId, studentId, T2);

        syncService.enrollStudent(courseCohortId, studentId, T1);

        assertFalse(activeRow(courseCohortId, studentId));
    }

    /** Una baja sin fila no impide una reinscripción real posterior. */
    @Test
    void aNewerEnrollmentAfterAnUnenrollmentWithoutRowActivates() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.unenrollStudent(courseCohortId, studentId, T2);
        syncService.enrollStudent(courseCohortId, studentId, T1);

        syncService.enrollStudent(courseCohortId, studentId, T3);

        assertTrue(activeRow(courseCohortId, studentId));
    }

    /** La marca de la baja no cuenta como alumno de la cohorte. */
    @Test
    void anUnenrollmentWithoutRowIsNotAnActiveStudent() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();

        syncService.unenrollStudent(courseCohortId, studentId, T2);

        assertThat(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(courseCohortId)).isEmpty();
        assertThat(studentCourses.findStudentIdsByCourseCohortId(courseCohortId)).isEmpty();
    }

    /** El listado de alumnos de la cohorte tampoco cuenta a quien se dio de baja. */
    @Test
    void anUnenrolledStudentIsNotListedInTheCohort() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);
        assertThat(studentCourses.findStudentIdsByCourseCohortId(courseCohortId)).containsExactly(studentId);

        syncService.unenrollStudent(courseCohortId, studentId, T2);

        assertThat(studentCourses.findStudentIdsByCourseCohortId(courseCohortId)).isEmpty();
    }

    /** Las filas previas a este control no tienen fecha: el primer evento se aplica. */
    @Test
    void aRowWithoutEventDateAcceptsTheFirstEvent() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity legacy = new StudentCourseEntity();
        legacy.setCourseCohortId(courseCohortId);
        legacy.setStudentId(studentId);
        legacy.setActive(true);
        studentCourses.save(legacy);

        syncService.unenrollStudent(courseCohortId, studentId, T1);

        assertFalse(activeRow(courseCohortId, studentId));
    }

    /** Una baja posterior a la lectura de Courses se sigue aplicando. */
    @Test
    void aPullDoesNotHideALaterUnenrollment() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);
        participants.setValidatedStudents(courseCohortId, Set.of(studentId));
        syncService.pullCohortEnrollments(courseCohortId, studentId);

        syncService.unenrollStudent(courseCohortId, studentId, Instant.now().plusSeconds(1));

        assertFalse(activeRow(courseCohortId, studentId));
    }

    /** Una baja reentregada, más vieja que la lectura, no deshace lo que Courses confirmó. */
    @Test
    void aReplayedUnenrollmentDoesNotUndoAPull() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);
        syncService.unenrollStudent(courseCohortId, studentId, T2);
        participants.setValidatedStudents(courseCohortId, Set.of(studentId));
        syncService.pullCohortEnrollments(courseCohortId, studentId);

        syncService.unenrollStudent(courseCohortId, studentId, T2);

        assertTrue(activeRow(courseCohortId, studentId));
    }

    /** Lo mismo cuando la fila la creó el pull y todavía no llegó ningún evento. */
    @Test
    void aRowCreatedByAPullKeepsTheReadDate() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        participants.setValidatedStudents(courseCohortId, Set.of(studentId));
        syncService.pullCohortEnrollments(courseCohortId, studentId);

        syncService.unenrollStudent(courseCohortId, studentId, T1);

        assertTrue(activeRow(courseCohortId, studentId));
    }

    /** Una baja aplicada mientras se leía Courses es más nueva que la lectura. */
    @Test
    void aPullDoesNotUndoAnUnenrollmentAppliedDuringTheRead() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);
        participants.setValidatedStudents(courseCohortId, Set.of(studentId));
        participants.onRead(() -> syncService.unenrollStudent(courseCohortId, studentId,
                Instant.now().plusSeconds(1)));

        syncService.pullCohortEnrollments(courseCohortId, studentId);

        assertFalse(activeRow(courseCohortId, studentId));
    }

    /**
     * La base guarda microsegundos y Courses manda más precisión: el valor guardado
     * no puede quedar por encima del mismo instante y rechazar un evento igual.
     */
    @Test
    void anEventWithTheSameInstantIsAppliedDespiteTheColumnPrecision() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Instant nanos = Instant.parse("2026-10-01T10:00:00.123456789Z");
        syncService.unenrollStudent(courseCohortId, studentId, nanos);

        syncService.enrollStudent(courseCohortId, studentId, nanos);

        assertTrue(activeRow(courseCohortId, studentId));
    }

    /** Guardar una foto vieja de la fila no retrocede la fecha del último evento. */
    @Test
    void aStaleSaveDoesNotRewindTheEventDate() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        syncService.enrollStudent(courseCohortId, studentId, T1);
        StudentCourseEntity stale = studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .orElseThrow();
        syncService.enrollStudent(courseCohortId, studentId, T3);
        stale.setTotalXp(10L);
        studentCourses.saveAndFlush(stale);

        syncService.unenrollStudent(courseCohortId, studentId, T2);

        assertTrue(activeRow(courseCohortId, studentId));
    }

    @Test
    void enrollmentSyncPreservesXpAndLivesChangedAfterAStaleRead() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity row = new StudentCourseEntity();
        row.setCourseCohortId(courseCohortId);
        row.setStudentId(studentId);
        row.setActive(true);
        row.setLives(3);
        studentCourses.saveAndFlush(row);

        StudentCourseEntity stale = studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .orElseThrow();
        StudentCourseEntity latest = studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .orElseThrow();
        latest.setTotalXp(500);
        latest.setLives(1);
        studentCourses.saveAndFlush(latest);

        syncService.unenrollStudent(courseCohortId, studentId, T1);
        syncService.enrollStudent(courseCohortId, studentId, T2);

        StudentCourseEntity persisted = studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .orElseThrow();
        assertTrue(persisted.isActive());
        assertThat(persisted.getTotalXp()).isEqualTo(500);
        assertThat(persisted.getLives()).isEqualTo(1);
        assertThat(stale.getTotalXp()).isZero();
    }

    private boolean activeRow(UUID courseCohortId, UUID studentId) {
        return studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .map(StudentCourseEntity::isActive)
                .orElse(false);
    }

    private static RoadmapEntity roadmap(UUID courseCohortId, boolean primary) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setName(primary ? "Roadmap principal" : "Roadmap secundario");
        roadmap.setPrimary(primary);
        return roadmap;
    }
}
