package com.utn.socialnotifications.notifications.templates.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.GlobalOrganizationScopeGuard;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateCreateRequest;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateDetailResponse;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateResponse;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateUpdateRequest;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.service.AdminIdentityResolver;
import com.utn.socialnotifications.notifications.templates.service.NotificationTemplateAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST API to administer notification templates (G02-T07): create, edit, list, inspect,
 * approve and deprecate. Authorization is added by G02-T09.
 */
@RestController
@RequestMapping("${app.api.private-path}/admin/notification-templates")
@Tag(name = "Notification templates", description = "Admin lifecycle of in-app notification templates")
@RequirePermission(value = "notifications.templates.write", legacyRoles = {"ADMIN"})
@SuppressWarnings("PMD.CommentSize")
public class NotificationTemplateAdminController {

    /** Default page size of the template list. */
    private static final int DEFAULT_PAGE_SIZE = 20;

    /** Maximum page size of the template list. */
    private static final int MAX_PAGE_SIZE = 100;

    /** Admin use cases. */
    private final NotificationTemplateAdminService adminService;

    /** Resolves who executes each operation. */
    private final AdminIdentityResolver identityResolver;

    /** Enforces platform-only access to the global catalog. */
    private final GlobalOrganizationScopeGuard platformScopeGuard;

    /**
     * Creates the controller.
     *
     * @param service admin use cases.
     * @param resolver admin identity resolver.
     */
    public NotificationTemplateAdminController(final NotificationTemplateAdminService service,
                                               final AdminIdentityResolver resolver) {
        this(service, resolver, new GlobalOrganizationScopeGuard(List.of()));
    }

    /**
     * Creates the controller with the configured platform account guard.
     *
     * @param service admin use cases.
     * @param resolver admin identity resolver.
     * @param platformScope global catalog scope guard.
     */
    @Autowired
    public NotificationTemplateAdminController(final NotificationTemplateAdminService service,
                                               final AdminIdentityResolver resolver,
                                               final GlobalOrganizationScopeGuard platformScope) {
        this.adminService = service;
        this.identityResolver = resolver;
        this.platformScopeGuard = platformScope;
    }

    /**
     * Creates a new template in draft state.
     *
     * @param request creation payload.
     * @param httpRequest current request, to resolve the admin identity.
     * @return the created template.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a notification template in draft state")
    public NotificationTemplateResponse create(@Valid @RequestBody final NotificationTemplateCreateRequest request,
                                               final HttpServletRequest httpRequest) {
        requirePlatformScope(httpRequest);
        return adminService.create(request, identityResolver.resolve(httpRequest));
    }

    /**
     * Edits a template, creating a new draft version when it was approved.
     *
     * @param templateId template identifier.
     * @param request edition payload.
     * @param httpRequest current request, to resolve the admin identity.
     * @return the resulting version.
     */
    @PutMapping("/{templateId}")
    @Operation(summary = "Edit a template, versioning it when it was approved")
    public NotificationTemplateResponse update(@PathVariable final String templateId,
                                               @Valid @RequestBody final NotificationTemplateUpdateRequest request,
                                               final HttpServletRequest httpRequest) {
        requirePlatformScope(httpRequest);
        return adminService.update(templateId, request, identityResolver.resolve(httpRequest));
    }

    /**
     * Lists one page of the latest version of every template.
     *
     * @param eventType optional event type filter.
     * @param status optional status filter.
     * @param pageable page and size (default 20, capped at 100).
     * @param httpRequest current request carrying trusted organization context.
     * @return matching templates page.
     */
    @GetMapping
    @Operation(summary = "List the latest version of each notification template")
    public PagedModel<NotificationTemplateResponse> list(@RequestParam(required = false) final String eventType,
                                                          @RequestParam(required = false) final TemplateStatus status,
                                                          @ParameterObject
                                                          @PageableDefault(size = DEFAULT_PAGE_SIZE) final Pageable pageable,
                                                          final HttpServletRequest httpRequest) {
        requirePlatformScope(httpRequest);
        int cappedSize = Math.min(Math.max(pageable.getPageSize(), 1), MAX_PAGE_SIZE);
        Pageable capped = cappedSize == pageable.getPageSize()
                ? pageable : org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), cappedSize, pageable.getSort());
        return new PagedModel<>(adminService.list(eventType, status, capped));
    }

    /**
     * Returns a template with its full version history.
     *
     * @param templateId template identifier.
     * @param httpRequest current request carrying trusted organization context.
     * @return the template detail.
     */
    @GetMapping("/{templateId}")
    @Operation(summary = "Get a notification template with its version history")
    public NotificationTemplateDetailResponse get(@PathVariable final String templateId,
                                                  final HttpServletRequest httpRequest) {
        requirePlatformScope(httpRequest);
        return adminService.get(templateId);
    }

    /**
     * Approves the latest draft version, deprecating the approved version in use.
     *
     * @param templateId template identifier.
     * @param httpRequest current request, to resolve the admin identity.
     * @return the approved version.
     */
    @PostMapping("/{templateId}/approve")
    @Operation(summary = "Approve the latest draft, deprecating the version currently in use")
    public NotificationTemplateResponse approve(@PathVariable final String templateId,
                                                final HttpServletRequest httpRequest) {
        requirePlatformScope(httpRequest);
        return adminService.approve(templateId, identityResolver.resolve(httpRequest));
    }

    /**
     * Deprecates the approved version in use of a template.
     *
     * @param templateId template identifier.
     * @param httpRequest current request, to resolve the admin identity.
     * @return the deprecated version.
     */
    @PostMapping("/{templateId}/deprecate")
    @Operation(summary = "Deprecate the approved version currently in use")
    public NotificationTemplateResponse deprecate(@PathVariable final String templateId,
                                                  final HttpServletRequest httpRequest) {
        requirePlatformScope(httpRequest);
        return adminService.deprecate(templateId, identityResolver.resolve(httpRequest));
    }

    private void requirePlatformScope(final HttpServletRequest request) {
        if (!"user".equals(request.getHeader(IdentityHeaders.PRINCIPAL_TYPE))) {
            throw new AccessDeniedException("Only end users may administer notification templates.");
        }
        if (!platformScopeGuard.allows(request)) {
            throw new AccessDeniedException("Global notification templates require a platform account.");
        }
    }

}
