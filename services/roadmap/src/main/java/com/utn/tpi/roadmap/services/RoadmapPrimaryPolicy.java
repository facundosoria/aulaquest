package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapPatch;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.SectionSource;
import org.springframework.http.HttpStatus;

/** Compatibilidad entre el origen de unidades y la selección del roadmap principal. */
final class RoadmapPrimaryPolicy {

    private RoadmapPrimaryPolicy() {
    }

    /**
     * Valida el origen efectivo antes de promover o editar el principal.
     * @param roadmap estado actual
     * @param patch cambios pedidos
     */
    static void requireCompatibleSource(RoadmapEntity roadmap, RoadmapPatch patch) {
        SectionSource effectiveSource = patch.sectionSource() != null
                ? patch.sectionSource() : roadmap.getSectionSource();
        boolean promotesOwn = Boolean.TRUE.equals(patch.primary()) && effectiveSource == SectionSource.OWN;
        if (promotesOwn || (roadmap.isPrimary() && patch.sectionSource() == SectionSource.OWN)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "roadmap.primary-own", roadmap.getId());
        }
    }
}
