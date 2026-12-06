package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.dtos.LevelDtos.StudentLevel;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Cálculo del nivel del alumno en el curso según la curva PAR-09 (HU-38).
 */
@Service
@RequiredArgsConstructor
public class LevelService {

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Parámetros efectivos de la cohorte, con fallback global. */
    private final EffectiveCourseParameterService parameters;

    /** XP del alumno en el ámbito: curso o roadmap propio (T-17.3). */
    private final XpScopeService xpScopes;

    /**
     * Obtiene el nivel actual del alumno en la cohorte indicada.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno autenticado
     * @return nivel del alumno y distancia al siguiente
     */
    public StudentLevel levelOf(UUID courseCohortId, UUID studentId) {
        return levelIn(XpScope.ofCourse(courseCohortId), studentId);
    }

    /**
     * Nivel del alumno en un ámbito (T-17.3): el del curso, o el de un roadmap
     * en modo ROADMAP con su XP propio. Exige matrícula activa en el curso.
     * @param scope ámbito del XP
     * @param studentId alumno
     * @return nivel del alumno y distancia al siguiente
     */
    public StudentLevel levelIn(XpScope scope, UUID studentId) {
        StudentCourseEntity entity = enrollmentResolver.requireEnrolled(scope.courseCohortId(), studentId);
        return resolve(xpScopes.xpOf(scope, entity), parameters.levelCurve(scope.courseCohortId()));
    }

    /**
     * Resuelve el nivel para XP ya calculado en un ámbito; la consulta remota a
     * Courses/Backoffice ocurre sin mantener abierta una transacción de base de datos.
     * @param courseCohortId cohorte del curso
     * @param totalXp XP acumulado en el ámbito solicitado
     * @return nivel y distancia al siguiente
     */
    public StudentLevel levelForXp(UUID courseCohortId, long totalXp) {
        return resolve(totalXp, parameters.levelCurve(courseCohortId));
    }

    /**
     * Resuelve el nivel a partir del XP acumulado y la curva PAR-09.
     * @param totalXp XP acumulado por el alumno en el curso
     * @param curve curva de niveles ordenada ascendente de Backoffice
     * @return desglose de nivel actual y distancia al siguiente
     */
    public static StudentLevel resolve(long totalXp, List<ParLevel> curve) {
        if (curve == null || curve.isEmpty()) {
            throw new IllegalArgumentException("La curva de niveles no puede estar vacía");
        }
        int currentIndex = 0;
        for (int i = 0; i < curve.size(); i++) {
            if (curve.get(i).xpRequired() <= totalXp) {
                currentIndex = i;
            } else {
                break;
            }
        }
        ParLevel current = curve.get(currentIndex);
        boolean maxLevel = currentIndex == curve.size() - 1;
        Long nextLevelXp = maxLevel ? null : (long) curve.get(currentIndex + 1).xpRequired();
        Long xpToNextLevel = maxLevel ? null : nextLevelXp - totalXp;
        return new StudentLevel(
                current.level(),
                totalXp,
                current.xpRequired(),
                nextLevelXp,
                xpToNextLevel,
                maxLevel
        );
    }
}
