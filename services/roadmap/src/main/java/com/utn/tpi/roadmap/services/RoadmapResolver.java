package com.utn.tpi.roadmap.services;

import ar.edu.utn.frc.tup.p4.authz.CallerContext;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.security.ServiceIdentity;
import com.utn.tpi.roadmap.security.StudentViewer;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapSummary;
import com.utn.tpi.roadmap.entities.BaseEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.groups.RoadmapVisibilityService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Único lugar que traduce la ruta a un roadmap (HT-17, T-17.2). Lo usan los
 * controllers antes de autorizar, para aplicar los mismos controles al curso
 * del roadmap que a la ruta por curso.
 */
@Service
public class RoadmapResolver {

    /** Roadmaps vigentes. */
    private final RoadmapRepository roadmaps;

    /** Guard that records organization mismatches without exposing the row tenant. */
    private final ResourceOrgGuard organizationGuard;

    /** Permission-based viewer classification. */
    private final PlatformAccess access;

    /** Lista visible y ordenada para cada alumno (T-61.2). */
    private final RoadmapManagementService management;

    /** Validación de acceso a roadmaps pedidos por id o curso. */
    private final RoadmapVisibilityService visibility;

    /**
     * @param roadmapRepository repositorio de roadmaps
     * @param resourceOrgGuard control de visibilidad por organización
     * @param platformAccess resolución de permisos de la request
     * @param roadmapManagement listado ordenado de roadmaps visibles
     * @param roadmapVisibility comprobación de visibilidad explícita
     */
    @Autowired
    public RoadmapResolver(RoadmapRepository roadmapRepository, ResourceOrgGuard resourceOrgGuard,
                           PlatformAccess platformAccess, RoadmapManagementService roadmapManagement,
                           RoadmapVisibilityService roadmapVisibility) {
        this.roadmaps = roadmapRepository;
        this.organizationGuard = resourceOrgGuard;
        this.access = platformAccess;
        this.management = roadmapManagement;
        this.visibility = roadmapVisibility;
    }

    /**
     * Constructor para pruebas de visibilidad por comisión.
     * @param roadmapRepository repositorio de roadmaps
     * @param platformAccess resolución de permisos de la request
     * @param roadmapManagement listado ordenado de roadmaps visibles
     * @param roadmapVisibility comprobación de visibilidad explícita
     */
    RoadmapResolver(RoadmapRepository roadmapRepository, PlatformAccess platformAccess,
                    RoadmapManagementService roadmapManagement, RoadmapVisibilityService roadmapVisibility) {
        this(roadmapRepository, null, platformAccess, roadmapManagement, roadmapVisibility);
    }

    /**
     * Resuelve el roadmap principal para staff y el principal visible o el
     * primero visible para estudiantes. Si el curso no tiene roadmaps conserva
     * una referencia vacía para que la ruta responda como antes.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return la referencia correspondiente al curso y a la identidad actual
     */
    public RoadmapRef ofCourse(UUID courseCohortId) {
        var studentId = StudentViewer.idOf(SecurityContextHolder.getContext().getAuthentication(), access);
        if (studentId.isPresent()) {
            var currentRoadmaps = roadmaps.findAllByCourseCohortId(courseCohortId);
            if (currentRoadmaps.isEmpty()) {
                recordCourseMismatch(courseCohortId);
                return RoadmapRef.primaryOf(courseCohortId, null);
            }
            var visibleRoadmaps = management.visibleTo(courseCohortId, studentId.get());
            RoadmapSummary selected = visibleRoadmaps.stream()
                    .filter(RoadmapSummary::primary)
                    .findFirst()
                    .orElseGet(() -> visibleRoadmaps.stream().findFirst()
                            .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "roadmap.not-visible")));
            return RoadmapRef.primaryOf(courseCohortId, selected.roadmapId());
        }

        var primary = roadmaps.findByCourseCohortIdAndPrimaryTrue(courseCohortId);
        if (primary.isEmpty()) {
            recordCourseMismatch(courseCohortId);
        }
        return RoadmapRef.primaryOf(courseCohortId, primary.map(BaseEntity::getId).orElse(null));
    }

    /**
     * Resolves a roadmap by id with organization and commission visibility.
     * @param roadmapId roadmap from the URL
     * @return the reference used for authorization
     * @throws ApiException 404 if missing or 403 if not visible to the student
     */
    public RoadmapRef ofRoadmap(UUID roadmapId) {
        return roadmaps.findById(roadmapId).map(roadmap -> {
            requireOrganization(roadmap.getOrganizationId());
            RoadmapRef ref = RoadmapRef.of(roadmap);
            StudentViewer.idOf(SecurityContextHolder.getContext().getAuthentication(), access)
                    .ifPresent(studentId -> visibility.requireVisible(roadmapId, studentId));
            return ref;
        }).orElseGet(() -> {
            if (organizationGuard != null) {
                roadmaps.findOrganizationIdByIdUnscoped(roadmapId).map(UUID::fromString).ifPresent(this::recordMismatch);
            }
            throw notFound(roadmapId);
        });
    }

    private void recordCourseMismatch(UUID courseCohortId) {
        if (organizationGuard != null) {
            roadmaps.findOrganizationIdByCourseUnscoped(courseCohortId)
                    .map(UUID::fromString)
                    .ifPresent(this::recordMismatch);
        }
    }

    @SuppressWarnings("PMD.EmptyCatchBlock")
    private void recordMismatch(UUID organizationId) {
        try {
            requireOrganization(organizationId);
        } catch (ResourceNotFoundException exception) {
            // Keep the route's domain response after the starter records the mismatch.
        }
    }

    private void requireOrganization(UUID organizationId) {
        if (organizationGuard == null) {
            return;
        }
        Object principal = SecurityContextHolder.getContext().getAuthentication() == null
                ? null : SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (principal instanceof ServiceIdentity service) {
            Set<String> scopes = Arrays.stream(service.scopes().split(","))
                    .map(String::trim)
                    .filter(scope -> !scope.isEmpty())
                    .collect(Collectors.toUnmodifiableSet());
            organizationGuard.require(CallerContext.service(service.serviceId(), scopes, null, null), organizationId);
            return;
        }
        organizationGuard.require(organizationId);
    }

    private static ApiException notFound(UUID roadmapId) {
        return new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found-by-id", roadmapId);
    }
}
