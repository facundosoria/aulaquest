package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Reglas de las subsecciones (HU-58 CA6, T-58.2): zonas dentro de otra sección
 * del mismo roadmap, anidadas hasta {@link #MAX_DEPTH} niveles, fijas a su
 * padre desde el alta.
 */
@Component
@RequiredArgsConstructor
public class SubsectionGuard {

    // Courses anida subsecciones hasta 5 niveles; Roadmap acepta los mismos
    // (antes uno solo, D4). Mover una zona a otro padre no está (S7): se da de
    // baja y se crea de nuevo. Dar de baja una sección con zonas vivas se
    // rechaza (S5) para no dejar zonas colgando de una que ya no existe.

    /** Niveles de subsecciones debajo de una unidad raíz, como en Courses. */
    public static final int MAX_DEPTH = 5;

    /** Unidades vigentes: una dada de baja no aparece. */
    private final SectionRepository sections;

    /**
     * Sección padre de una subsección nueva.
     *
     * @param roadmap roadmap donde se crea la subsección
     * @param parentId padre pedido
     * @return el padre, vigente, del mismo roadmap y con lugar para un nivel más
     */
    public SectionEntity requireParent(RoadmapEntity roadmap, UUID parentId) {
        SectionEntity parent = sections.findById(parentId)
                .filter(candidate -> candidate.getRoadmap().getId().equals(roadmap.getId()))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "section.parent-invalid", parentId));
        if (parent.depth() >= MAX_DEPTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "section.too-deep", parentId, MAX_DEPTH);
        }
        return parent;
    }

    /**
     * Rechaza una edición que pida cambiar de padre: null deja el que tiene.
     *
     * @param section unidad editada
     * @param requestedParentId padre pedido en el body, o null
     */
    public void requireSameParent(SectionEntity section, UUID requestedParentId) {
        if (requestedParentId == null) {
            return;
        }
        if (!Objects.equals(section.parentSectionId(), requestedParentId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "section.parent-immutable", section.getId());
        }
    }

    /**
     * Rechaza la baja de una unidad que todavía tiene subsecciones vigentes.
     *
     * @param section unidad que se quiere dar de baja
     */
    public void requireNoSubsections(SectionEntity section) {
        long alive = section.getSubsections().size();
        if (alive > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "section.has-subsections", section.getId(), alive);
        }
    }

    /**
     * Rechaza que una zona exija a una sección que la contiene, o una
     * sección a una de sus zonas, a cualquier profundidad.
     *
     * @param section unidad o zona que exigiría los requisitos
     * @param prerequisiteIds hojas de la regla pedida, también las de grupos
     */
    public void requireNoContainment(SectionEntity section, Collection<UUID> prerequisiteIds) {
        // Se trabarían: la zona no abre sin entrar a sus ancestros, y una
        // sección no se completa sin los obligatorios de todas sus zonas. Va
        // antes que el detector de ciclos para que el editor diga qué pasa.
        Set<UUID> related = new HashSet<>(section.ancestorIds());
        section.descendants().forEach(zone -> related.add(zone.getId()));
        prerequisiteIds.stream()
                .filter(related::contains)
                .findFirst()
                .ifPresent(prerequisiteId -> {
                    throw new ApiException(HttpStatus.CONFLICT, "section.prerequisite-containment",
                            section.getId(), prerequisiteId);
                });
    }
}
