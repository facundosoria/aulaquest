package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.layout.LayoutDocument;
import com.utn.tpi.roadmap.layout.RoadmapLayoutService;
import com.utn.tpi.roadmap.common.web.RawResponse;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.security.StudentViewer;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Layout compartido del editor del roadmap. */
@RestController
@RequestMapping("${app.api.private-path}/roadmaps/{roadmapId}/layout")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class RoadmapLayoutController {
    /** Clasificación por permisos del actor. */
    private final PlatformAccess access;
    /** Operaciones sobre el layout. */
    private final RoadmapLayoutService layouts;
    /** Resuelve el roadmap y valida acceso del alumno. */
    private final RoadmapResolver roadmaps;
    /** Titularidad del curso para profesores. */
    private final CohortOwnershipClient ownership;

    /** Lee el documento para el actor y su comisión.
     * @param roadmapId roadmap
     * @param groupId comisión opcional
     * @param authentication actor
     * @return documento y ETag
     */
    @GetMapping
    @RawResponse
    @RequirePermission(value = "roadmap.graph.read", legacyRoles = {"STUDENT", "ADMIN", "GESTOR", "PROFESSOR"})
    public ResponseEntity<LayoutDocument> get(@PathVariable UUID roadmapId,
                                               @RequestParam(name = "group_id", required = false) UUID groupId,
                                               Authentication authentication) {
        requireHuman(authentication);
        RoadmapRef ref = roadmaps.ofRoadmap(roadmapId);
        if (StudentViewer.idOf(authentication, access).isEmpty()) {
            requireEditor(ref, authentication);
        }
        return response(layouts.read(ref, authentication, groupId));
    }

    /** Reemplaza la vista completa.
     * @param roadmapId roadmap
     * @param ifMatch etiqueta de la vista del editor
     * @param document documento completo
     * @param authentication actor
     * @return documento y nueva etiqueta
     */
    @PutMapping
    @RawResponse
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public ResponseEntity<LayoutDocument> put(@PathVariable UUID roadmapId,
                                               @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                               @RequestBody LayoutDocument document,
                                               Authentication authentication) {
        RoadmapRef ref = roadmaps.ofRoadmap(roadmapId);
        requireEditor(ref, authentication);
        return response(layouts.replace(ref, ifMatch, document, authentication));
    }

    /** Restablece la vista completa.
     * @param roadmapId roadmap
     * @param ifMatch etiqueta de la vista del editor
     * @param authentication actor
     * @return 204
     */
    @DeleteMapping
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public ResponseEntity<Void> delete(@PathVariable UUID roadmapId,
                                       @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                       Authentication authentication) {
        RoadmapRef ref = roadmaps.ofRoadmap(roadmapId);
        requireEditor(ref, authentication);
        layouts.reset(ref, ifMatch, authentication);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private void requireEditor(RoadmapRef ref, Authentication authentication) {
        if (!(authentication.getPrincipal() instanceof UUID userId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", ref.courseCohortId());
        }
        if (!access.isPlatformStaff() && !ownership.isOwner(userId, ref.courseCohortId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", ref.courseCohortId());
        }
    }

    private void requireHuman(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof UUID)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", "identity");
        }
    }

    private ResponseEntity<LayoutDocument> response(RoadmapLayoutService.View view) {
        return ResponseEntity.ok().eTag(view.etag()).cacheControl(CacheControl.noCache().cachePrivate())
                .varyBy("Authorization", "Cookie", "X-User-Id", "X-User-Roles", "X-Principal-Type",
                        "X-Organization-Id")
                .body(view.document());
    }
}
