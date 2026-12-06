package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Doble en memoria de las comisiones de Courses (HT-10, T-10.2). Vive en
 * {@code src/test} y solo se publica con {@code app.clients.course-groups.mode=stub}.
 * Arranca sin comisiones; cada test registra las que necesita y puede simular
 * la caída de Courses.
 */
public final class InMemoryCourseGroupsClient implements CourseGroupsClient {

    /** Mismo orden que el cliente real: por nombre. */
    private static final Comparator<CourseGroup> BY_NAME =
            Comparator.comparing(CourseGroup::name, String.CASE_INSENSITIVE_ORDER);

    /** Comisiones de cada cohorte. */
    private final Map<UUID, Map<UUID, CourseGroup>> groups = new ConcurrentHashMap<>();

    /** Comisiones de cada alumno, por cohorte. */
    private final Map<UUID, Map<UUID, List<CourseGroup>>> memberships = new ConcurrentHashMap<>();

    /** Si Courses no responde. */
    private final AtomicBoolean unavailable = new AtomicBoolean();

    /** Si Courses responde 404 por la cohorte. */
    private final AtomicBoolean cohortMissing = new AtomicBoolean();

    @Override
    public List<CourseGroup> groupsOf(UUID courseCohortId) {
        failIfUnavailable(courseCohortId);
        return groups.getOrDefault(courseCohortId, Map.of()).values().stream().sorted(BY_NAME).toList();
    }

    @Override
    public Map<UUID, List<CourseGroup>> groupsByStudent(UUID courseCohortId) {
        failIfUnavailable(courseCohortId);
        return Map.copyOf(memberships.getOrDefault(courseCohortId, Map.of()));
    }

    /**
     * Registra una comisión en la cohorte.
     * @param courseCohortId cohorte dueña
     * @param group comisión que Courses devolverá
     */
    public void addGroup(UUID courseCohortId, CourseGroup group) {
        groups.computeIfAbsent(courseCohortId, cohort -> new LinkedHashMap<>()).put(group.id(), group);
    }

    /**
     * Fija las comisiones de un alumno; sin comisiones queda matriculado y sin grupo.
     * Las comisiones se registran también en la cohorte.
     * @param courseCohortId cohorte del alumno
     * @param studentId alumno
     * @param studentGroups comisiones a las que pertenece
     */
    public void assign(UUID courseCohortId, UUID studentId, CourseGroup... studentGroups) {
        for (CourseGroup group : studentGroups) {
            addGroup(courseCohortId, group);
        }
        memberships.computeIfAbsent(courseCohortId, cohort -> new ConcurrentHashMap<>())
                .put(studentId, List.of(studentGroups).stream().sorted(BY_NAME).toList());
    }

    /**
     * Simula que Courses no responde.
     * @param down true para que la próxima llamada falle
     */
    public void setUnavailable(boolean down) {
        unavailable.set(down);
    }

    /**
     * Simula que Courses responde 404 por la cohorte, como el cliente real.
     * @param missing true para que la próxima llamada falle con course.cohort-not-found
     */
    public void setCohortMissing(boolean missing) {
        cohortMissing.set(missing);
    }

    /** Deja el doble limpio para el siguiente escenario. */
    public void reset() {
        groups.clear();
        memberships.clear();
        unavailable.set(false);
        cohortMissing.set(false);
    }

    private void failIfUnavailable(UUID courseCohortId) {
        if (unavailable.get()) {
            throw new GroupsUnavailableException(new IllegalStateException("Courses no responde (doble)"));
        }
        if (cohortMissing.get()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "course.cohort-not-found", courseCohortId);
        }
    }
}
