package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RelationDtos.HiddenTypesRequest;
import com.utn.tpi.roadmap.dtos.RelationDtos.HiddenTypesResponse;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationPatch;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationRequest;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.TypedRelationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Relaciones con tipo de un roadmap (HU-65, T-65.5). Mismo permiso que el
 * editor del grafo: ADMIN, GESTOR o el profesor dueño del curso.
 */
@RestController
@RequestMapping("${app.api.private-path}/roadmaps/{roadmapId}")
@RequiredArgsConstructor
@Tag(name = "Roadmap relations")
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public class TypedRelationController {

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Lógica de las relaciones. */
    private final TypedRelationService relations;

    /** Roadmap de la ruta, con el curso contra el que se autoriza. */
    private final RoadmapResolver roadmaps;

    /** Dueño de la cohorte (Courses/Tema 02). */
    private final CohortOwnershipClient ownership;

    /**
     * Las relaciones del roadmap, de los cinco tipos.
     *
     * @param roadmapId roadmap
     * @param professorId X-User-Id que puso el Gateway
     * @return primero los requires y después las informativas
     */
    @GetMapping("/relations")
    @RequirePermission(value = "roadmap.graph-tools.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Relaciones del roadmap",
            description = "Los cinco tipos de DEC-018. Los requires salen de los prerrequisitos y se editan con "
                    + "las reglas del nodo o de la unidad; affects_unlock es true solo en ellos.")
    public List<RelationResponse> list(@PathVariable UUID roadmapId,
                                       @AuthenticationPrincipal UUID professorId) {
        requireReadOwner(roadmapId, professorId);
        return relations.list(roadmapId);
    }

    /**
     * Alta de una relación informativa entre dos nodos o dos unidades.
     *
     * @param roadmapId roadmap de las dos piezas
     * @param professorId X-User-Id que puso el Gateway
     * @param request origen, destino, tipo, nombre y visibilidad
     * @return la relación creada
     */
    @PostMapping("/relations")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Crear una relación informativa",
            description = "recommends, belongs_to, related_to o part_of entre dos nodos o dos unidades del "
                    + "roadmap. 400 relation.requires-uses-rules para requires, relation.type-unknown, "
                    + "relation.self o relation.endpoints-invalid; 409 relation.duplicate o course.archived.")
    public RelationResponse create(@PathVariable UUID roadmapId,
                                   @AuthenticationPrincipal UUID professorId,
                                   @Valid @RequestBody RelationRequest request) {
        requireWriteOwner(roadmapId, professorId);
        return relations.create(roadmapId, request);
    }

    /**
     * Edición parcial de una relación informativa: tipo, nombre y visibilidad.
     * @param roadmapId roadmap de la relación
     * @param relationId relación informativa
     * @param professorId X-User-Id que puso el Gateway
     * @param request campos a cambiar; los ausentes no se tocan
     * @return la relación actualizada
     */
    @PatchMapping("/relations/{relationId}")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Editar una relación informativa",
            description = "Cambia el tipo del catálogo, el nombre o la visibilidad; los campos ausentes no se "
                    + "tocan. 400 relation.requires-uses-rules para requires y relation.type-unknown fuera del "
                    + "catálogo; 404 relation.not-found; 409 relation.duplicate si el tipo ya une ese par.")
    public RelationResponse update(@PathVariable UUID roadmapId, @PathVariable UUID relationId,
                                   @AuthenticationPrincipal UUID professorId,
                                   @Valid @RequestBody RelationPatch request) {
        requireWriteOwner(roadmapId, professorId);
        return relations.update(roadmapId, relationId, request);
    }

    /**
     * Baja lógica de una relación informativa.
     *
     * @param roadmapId roadmap de la relación
     * @param relationId relación
     * @param professorId X-User-Id que puso el Gateway
     */
    @DeleteMapping("/relations/{relationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Borrar una relación informativa",
            description = "Baja lógica. 404 relation.not-found si no es una relación informativa del roadmap; "
                    + "los requires se quitan desde las reglas.")
    public void delete(@PathVariable UUID roadmapId, @PathVariable UUID relationId,
                       @AuthenticationPrincipal UUID professorId) {
        requireWriteOwner(roadmapId, professorId);
        relations.delete(roadmapId, relationId);
    }

    /**
     * Reemplaza los tipos ocultos: los que no vienen se vuelven a mostrar.
     *
     * @param roadmapId roadmap
     * @param professorId X-User-Id que puso el Gateway
     * @param request tipos a ocultar
     * @return los tipos ocultos que quedaron
     */
    @PutMapping("/hidden-relation-types")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Ocultar tipos de relación",
            description = "Ocultar requires solo cambia el dibujo, no el desbloqueo (HU-65 CA3).")
    public HiddenTypesResponse replaceHiddenTypes(@PathVariable UUID roadmapId,
                                                  @AuthenticationPrincipal UUID professorId,
                                                  @Valid @RequestBody HiddenTypesRequest request) {
        requireWriteOwner(roadmapId, professorId);
        return relations.replaceHiddenTypes(roadmapId, request.hiddenTypes());
    }

    // Igual que GraphController: el staff de plataforma lee cualquier curso
    // (DEC-009); el profesor, solo los suyos. 404 antes que 403 si no existe.
    private void requireReadOwner(UUID roadmapId, UUID professorId) {
        UUID courseCohortId = roadmaps.ofRoadmap(roadmapId).courseCohortId();
        if (!access.isPlatformStaff() && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }

    // La escritura exige el bypass de escritura (cohort.write), no el de lectura.
    private void requireWriteOwner(UUID roadmapId, UUID professorId) {
        UUID courseCohortId = roadmaps.ofRoadmap(roadmapId).courseCohortId();
        if (!access.isCohortManager() && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }
}
