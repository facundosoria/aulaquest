package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import org.springframework.http.HttpStatus;

import java.util.UUID;

/**
 * Roadmap que resolvió la ruta (HT-17, T-17.2): el principal del curso o el
 * pedido por id. Las dos rutas comparten los servicios a través de él.
 * @param courseCohortId curso del roadmap: contra él se autoriza
 * @param roadmapId roadmap; null si el curso todavía no tiene principal
 * @param byRoadmap true si la ruta nombró el roadmap por id
 */
public record RoadmapRef(UUID courseCohortId, UUID roadmapId, boolean byRoadmap) {

    /**
     * Ruta por curso: su roadmap principal, si ya tiene.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param primaryId roadmap principal; null si no tiene
     * @return la referencia
     */
    public static RoadmapRef primaryOf(UUID courseCohortId, UUID primaryId) {
        return new RoadmapRef(courseCohortId, primaryId, false);
    }

    /**
     * Ruta por roadmap: el roadmap pedido, con su curso.
     * @param roadmap roadmap vigente
     * @return la referencia
     */
    public static RoadmapRef of(RoadmapEntity roadmap) {
        return new RoadmapRef(roadmap.getCourseCohortId(), roadmap.getId(), true);
    }

    /**
     * Id del roadmap, exigiendo que exista.
     * @return el id
     * @throws ApiException 404 si no hay roadmap
     */
    public UUID requireRoadmapId() {
        if (roadmapId == null) {
            throw notFound();
        }
        return roadmapId;
    }

    /**
     * Si el recurso (nodo, sección) cuelga de este roadmap.
     * @param owner roadmap del recurso
     * @return true si es el mismo roadmap
     */
    public boolean contains(RoadmapEntity owner) {
        return roadmapId != null && roadmapId.equals(owner.getId());
    }

    /**
     * 404 con el id que vino en la ruta: curso sin roadmap o roadmap inexistente.
     * @return el error a lanzar
     */
    public ApiException notFound() {
        return byRoadmap
                ? new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found-by-id", roadmapId)
                : new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found", courseCohortId);
    }
}
