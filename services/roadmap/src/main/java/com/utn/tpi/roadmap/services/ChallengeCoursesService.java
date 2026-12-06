package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ChallengeCourseDto;
import com.utn.tpi.roadmap.dtos.ChallengeWorldDto;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.security.PlatformAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Dónde está asignado un desafío (#216, HU-74). ADMIN y GESTOR ven todos los
 * cursos; el PROFESSOR solo aquellos de los que es dueño, según Courses. Sin
 * esa respuesta falla cerrado: no se muestra un curso sin confirmar el dueño.
 */
@Service
@RequiredArgsConstructor
public class ChallengeCoursesService {

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Repositorio de nodos del roadmap. */
    private final NodeRepository nodeRepository;

    /** Dueño de la cohorte (Courses, M2M). */
    private final CohortOwnershipClient ownership;

    /**
     * Lista los pares curso y nodo que tienen asignado el desafío.
     * @param challengeId identificador del desafío
     * @param professorId usuario autenticado
     * @return pares visibles para ese usuario; 503 si Courses no responde
     */
    public List<ChallengeCourseDto> coursesOf(UUID challengeId, UUID professorId) {
        List<ChallengeCourseDto> pairs = nodeRepository.findCoursesByChallengeId(challengeId);
        if (access.isPlatformStaff()) {
            return pairs;
        }
        Set<UUID> ownedCourses = pairs.stream()
                .map(ChallengeCourseDto::courseId)
                .distinct()
                .filter(courseId -> ownership.isOwner(professorId, courseId))
                .collect(Collectors.toSet());
        return pairs.stream().filter(pair -> ownedCourses.contains(pair.courseId())).toList();
    }

    /**
     * Mundo y sección del desafío. Si está en más de un curso y no se indica
     * uno, vale el primero del orden determinístico del repositorio.
     * @param challengeId identificador del desafío
     * @param courseId curso o cohorte opcional
     * @return información del mundo y sección
     * @throws ApiException 404 si el desafío no está en ningún nodo
     */
    public ChallengeWorldDto worldOf(UUID challengeId, UUID courseId) {
        List<ChallengeWorldDto> worlds = nodeRepository.findWorldsByChallengeId(challengeId, courseId);
        if (worlds.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "challenge.not-found-in-roadmap", challengeId);
        }
        return worlds.get(0);
    }
}
