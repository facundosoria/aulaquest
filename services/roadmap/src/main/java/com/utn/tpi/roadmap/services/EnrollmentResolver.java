package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Matrícula activa del alumno en la cohorte, con el fallback pull de HU-48
 * (T9): si el alumno no figura en {@code student_course}, se reconcilia por
 * lote contra Courses ({@link CourseCohortSyncService#pullCohortEnrollments})
 * antes de decidir. Si Courses no responde, sube {@code 503} (nunca se
 * convierte en {@code not_enrolled}) y no lo resuelve como no matriculado.
 * Lo comparten el Gate y los servicios que leen datos del alumno.
 */
@Service
@RequiredArgsConstructor
public class EnrollmentResolver {

    /** Estado de estudiantes por cohorte. */
    private final StudentCourseRepository studentCourses;

    /** Reconciliación de matrículas desde Courses. */
    private final CourseCohortSyncService enrollments;

    /**
     * Devuelve la matrícula activa del alumno, reconciliando con Courses si no
     * está localmente. No lanza si no está matriculado.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno consultado
     * @return la matrícula activa, o vacío si Courses no lo reporta
     */
    public Optional<StudentCourseEntity> findEnrolled(UUID courseCohortId, UUID studentId) {
        Optional<StudentCourseEntity> local = active(courseCohortId, studentId);
        if (local.isPresent()) {
            return local;
        }
        if (enrollments.pullCohortEnrollments(courseCohortId, studentId).contains(studentId)) {
            return active(courseCohortId, studentId);
        }
        return Optional.empty();
    }

    /**
     * Igual que {@link #findEnrolled}, pero responde {@code true}/{@code false}
     * sin excepción (lo usa el Gate, que devuelve la razón funcional).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno consultado
     * @return true si el alumno queda matriculado
     */
    public boolean ensureEnrolled(UUID courseCohortId, UUID studentId) {
        return findEnrolled(courseCohortId, studentId).isPresent();
    }

    /**
     * Solo mira {@code student_course}, sin consultar Courses. Lo usa el Gate
     * cuando el curso está archivado, para no depender de Courses en un caso
     * que igual responde {@code course_archived}.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno consultado
     * @return true si tiene matrícula activa local
     */
    public boolean isLocallyEnrolled(UUID courseCohortId, UUID studentId) {
        return active(courseCohortId, studentId).isPresent();
    }

    /**
     * Exige matrícula activa (403 {@code student.not-enrolled} si no la hay),
     * reconciliando con Courses antes de decidir.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno consultado
     * @return la matrícula activa
     */
    public StudentCourseEntity requireEnrolled(UUID courseCohortId, UUID studentId) {
        return findEnrolled(courseCohortId, studentId)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseCohortId));
    }

    private Optional<StudentCourseEntity> active(UUID courseCohortId, UUID studentId) {
        return studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .filter(StudentCourseEntity::isActive);
    }
}
