package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.BackofficeParameterResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.courseParameter.BackofficeParameterCache;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Exposes organization-effective parameters to authenticated microservices. */
@Controller
@SuppressWarnings("PMD.CommentSize")
public class CourseParametersController implements CourseParametersApi {

    /** Cache containing effective values by organization and key. */
    private final BackofficeParameterCache parameterCache;

    /**
     * Creates the service-to-service parameter controller.
     *
     * @param cache latest global parameter snapshot
     */
    public CourseParametersController(BackofficeParameterCache cache) {
        this.parameterCache = cache;
    }

    /**
     * Returns organization-effective parameters filtered for the requesting microservice.
     *
     * @param key optional parameter key filter
     * @param consumer optional consumer group filter
     * @return matching cached parameters
     */
    @Override
    @PreAuthorize("hasRole('MS') and hasAuthority('course.parameters.read')")
    @RequirePermission(value = "course.parameters.read", serviceScopes = "course.parameters.read")
    public ResponseEntity<List<BackofficeParameterResponseDto>> getCourseParameters(String key, String consumer) {
        UUID organizationId = OrganizationScope.requireCurrent();
        List<BackofficeParameterResponseDto> dtos = parameterCache.find(organizationId, key, consumer).stream()
                .map(this::toDto)
                .toList();
        return ResponseEntity.ok(dtos);
    }

    private BackofficeParameterResponseDto toDto(BackofficeParameterResponse p) {
        if (p == null) {
            return null;
        }
        OffsetDateTime parsedUpdatedAt = null;
        if (p.getUpdatedAt() != null && !p.getUpdatedAt().isBlank()) {
            try {
                parsedUpdatedAt = OffsetDateTime.parse(p.getUpdatedAt());
            } catch (Exception ignored) {
                // Keep null if unparseable
            }
        }
        return new BackofficeParameterResponseDto()
                .key(p.getKey())
                .name(p.getName())
                .description(p.getDescription())
                .value(p.getValue())
                .version(p.getVersion())
                .status(p.getStatus())
                .valueType(p.getValueType())
                .consumers(p.getConsumers())
                .parameterType(p.getParameterType())
                .constraints(p.getConstraints())
                .updatedAt(parsedUpdatedAt);
    }
}
