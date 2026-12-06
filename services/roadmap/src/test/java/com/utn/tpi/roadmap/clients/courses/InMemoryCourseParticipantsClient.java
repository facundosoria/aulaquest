package com.utn.tpi.roadmap.clients.courses;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Doble en memoria del lote de participantes de Courses (HU-48, T9). Vive en
 * {@code src/test} y solo se publica con
 * {@code app.clients.course-participants.mode=stub}. Arranca sin participantes;
 * cada test registra las matrículas validadas que necesita y puede simular la
 * caída de Courses.
 */
public final class InMemoryCourseParticipantsClient implements CourseParticipantsClient {

    /** Alumnos con matrícula validada de cada cohorte. */
    private final Map<UUID, Set<UUID>> validated = new ConcurrentHashMap<>();

    /** Profesores asignados a cada cohorte. */
    private final Map<UUID, Set<UUID>> professors = new ConcurrentHashMap<>();

    /** Si Courses no responde. */
    private final AtomicBoolean unavailable = new AtomicBoolean();

    /** Se ejecuta en cada lectura, en el mismo hilo que la llama. */
    private volatile Runnable readProbe = () -> { };

    @Override
    public Set<UUID> validatedStudentIds(UUID courseCohortId) {
        readProbe.run();
        failIfUnavailable();
        return Set.copyOf(validated.getOrDefault(courseCohortId, Set.of()));
    }

    @Override
    public Set<UUID> assignedProfessorIds(UUID courseCohortId) {
        readProbe.run();
        failIfUnavailable();
        return Set.copyOf(professors.getOrDefault(courseCohortId, Set.of()));
    }

    /**
     * Fija las matrículas validadas que Courses devolverá para la cohorte.
     * @param courseCohortId cohorte consultada
     * @param studentIds alumnos con matrícula validada
     */
    public void setValidatedStudents(UUID courseCohortId, Set<UUID> studentIds) {
        validated.put(courseCohortId, Set.copyOf(studentIds));
    }

    /**
     * Fija los profesores asignados que Courses devolverá para la cohorte.
     * @param courseCohortId cohorte consultada
     * @param professorIds profesores asignados
     */
    public void setAssignedProfessors(UUID courseCohortId, Set<UUID> professorIds) {
        professors.put(courseCohortId, Set.copyOf(professorIds));
    }

    /**
     * Simula que Courses no responde.
     * @param down true para que la próxima llamada falle
     */
    public void setUnavailable(boolean down) {
        unavailable.set(down);
    }

    /**
     * Registra una acción que corre durante la lectura, para observar lo que
     * pasa mientras se espera a Courses.
     * @param probe acción a ejecutar en cada lectura
     */
    public void onRead(Runnable probe) {
        readProbe = probe;
    }

    /** Deja el doble limpio para el siguiente escenario. */
    public void reset() {
        validated.clear();
        professors.clear();
        unavailable.set(false);
        readProbe = () -> { };
    }

    private void failIfUnavailable() {
        // one-shot: la falla simulada no debe filtrarse a otros tests por orden de ejecucion.
        if (unavailable.compareAndSet(true, false)) {
            throw new ParticipantsUnavailableException(new IllegalStateException("Courses no responde (doble)"));
        }
    }
}
