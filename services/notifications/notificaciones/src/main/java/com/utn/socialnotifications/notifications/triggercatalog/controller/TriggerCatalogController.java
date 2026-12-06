package com.utn.socialnotifications.notifications.triggercatalog.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.GlobalOrganizationScopeGuard;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.dto.CreateTriggerRequest;
import com.utn.socialnotifications.notifications.triggercatalog.dto.TriggerResponse;
import com.utn.socialnotifications.notifications.triggercatalog.dto.UpdateTriggerRequest;
import com.utn.socialnotifications.notifications.triggercatalog.service.TriggerCatalogService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative REST API for the notification trigger catalog.
 */
@RestController
@RequestMapping("${app.api.private-path}/admin/notification-triggers")
@RequirePermission(value = "notifications.triggers.write", legacyRoles = {"ADMIN"})
public class TriggerCatalogController {

    /** Trigger catalog use cases. */
    private final TriggerCatalogService triggerCatalogService;

    /** Enforces platform-only access to the global catalog. */
    private final GlobalOrganizationScopeGuard platformScopeGuard;

    /**
     * Creates the controller.
     *
     * @param service trigger catalog use cases.
     */
    public TriggerCatalogController(final TriggerCatalogService service) {
        this(service, new GlobalOrganizationScopeGuard(List.of()));
    }

    /**
     * Creates the controller with the configured platform account guard.
     *
     * @param service trigger catalog use cases.
     * @param platformScope global catalog scope guard.
     */
    @Autowired
    public TriggerCatalogController(final TriggerCatalogService service,
                                    final GlobalOrganizationScopeGuard platformScope) {
        this.triggerCatalogService = service;
        this.platformScopeGuard = platformScope;
    }

    /**
     * Registers a new notification trigger when the template reference is available.
     *
     * @param request validated creation payload.
     * @param principal authenticated gateway principal carrying the admin identity.
     * @param httpRequest current request carrying trusted organization context.
     * @return created trigger with its location.
     */
    @PostMapping
    @ApiResponse(responseCode = "201", description = "Trigger created; Location points to it")
    public ResponseEntity<TriggerResponse> create(@Valid @RequestBody final CreateTriggerRequest request,
                                                  @AuthenticationPrincipal final GatewayPrincipal principal,
                                                  final HttpServletRequest httpRequest) {
        requirePlatformScope(httpRequest);
        TriggerCatalogCacheEntry created = triggerCatalogService.create(
                request.triggerId(), request.triggerName(), request.templateId(), adminId(principal), request.reason());
        return ResponseEntity.created(URI.create("/api/notifications/admin/notification-triggers/" + created.triggerId()))
                .body(TriggerResponse.from(created));
    }

    /**
     * Lists every registered notification trigger, cache first.
     *
     * @param httpRequest current request carrying trusted organization context.
     * @return catalog entries as API responses.
     */
    @GetMapping
    public List<TriggerResponse> list(final HttpServletRequest httpRequest) {
        requirePlatformScope(httpRequest);
        return triggerCatalogService.list().stream().map(TriggerResponse::from).toList();
    }

    /** Updates a notification trigger's template or status.
     * @param triggerId trigger business key.
     * @param request validated update payload.
     * @param principal authenticated gateway principal carrying the admin identity.
     * @param httpRequest current request carrying trusted organization context.
     * @return updated trigger.
     */
    @PatchMapping("/{triggerId}")
    public TriggerResponse update(@PathVariable final String triggerId,
                                  @Valid @RequestBody final UpdateTriggerRequest request,
                                  @AuthenticationPrincipal final GatewayPrincipal principal,
                                  final HttpServletRequest httpRequest) {
        requirePlatformScope(httpRequest);
        TriggerCatalogCacheEntry updated = triggerCatalogService.update(
                triggerId, adminId(principal), request.reason(), request.templateId(), request.status());
        return TriggerResponse.from(updated);
    }

    /**
     * Resolves the admin identity from the authenticated gateway principal.
     *
     * @param principal authenticated principal.
     * @return admin subject id.
     */
    private String adminId(final GatewayPrincipal principal) {
        if (principal == null || principal.subjectId() == null || principal.subjectId().isBlank()) {
            throw ApiException.missingUserIdentity();
        }
        return principal.subjectId();
    }

    private void requirePlatformScope(final HttpServletRequest request) {
        if (!platformScopeGuard.allows(request)) {
            throw new AccessDeniedException("Global notification triggers require a platform account.");
        }
    }
}
