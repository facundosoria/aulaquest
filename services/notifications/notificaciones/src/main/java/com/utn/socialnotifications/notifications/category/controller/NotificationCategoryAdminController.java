package com.utn.socialnotifications.notifications.category.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.GlobalOrganizationScopeGuard;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.category.dto.AssignTypeRequest;
import com.utn.socialnotifications.notifications.category.dto.CategoryResponse;
import com.utn.socialnotifications.notifications.category.dto.CreateCategoryRequest;
import com.utn.socialnotifications.notifications.category.dto.TypeMappingResponse;
import com.utn.socialnotifications.notifications.category.dto.UpdateCategoryRequest;
import com.utn.socialnotifications.notifications.category.service.NotificationCategoryService;
import com.utn.socialnotifications.notifications.category.service.NotificationCategoryService.CategoryEdit;
import com.utn.socialnotifications.notifications.category.service.NotificationCategoryService.NewCategory;
import com.utn.socialnotifications.notifications.category.service.NotificationTypeMappingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Admin endpoints of the notification category catalog: the categories the bell filter shows and
 * the type each one groups. Every change requires a reason and is audited.
 */
@SuppressWarnings("PMD.CommentSize")
@RestController
@RequestMapping("${app.api.private-path}/admin/notification-categories")
@RequirePermission(value = "notifications.categories.write", legacyRoles = {"ADMIN"})
public class NotificationCategoryAdminController {

    /** Category operations. */
    private final NotificationCategoryService categoryService;

    /** Type mapping operations. */
    private final NotificationTypeMappingService mappingService;

    /** Enforces platform-only access to the global catalog. */
    private final GlobalOrganizationScopeGuard platformScopeGuard;

    /**
     * Creates the controller.
     *
     * @param categories category operations.
     * @param mappings type mapping operations.
     */
    public NotificationCategoryAdminController(final NotificationCategoryService categories,
                                               final NotificationTypeMappingService mappings) {
        this(categories, mappings, new GlobalOrganizationScopeGuard(List.of()));
    }

    /**
     * Creates the controller with the configured platform account guard.
     *
     * @param categories category operations.
     * @param mappings type mapping operations.
     * @param platformScope global catalog scope guard.
     */
    @Autowired
    public NotificationCategoryAdminController(final NotificationCategoryService categories,
                                               final NotificationTypeMappingService mappings,
                                               final GlobalOrganizationScopeGuard platformScope) {
        this.categoryService = categories;
        this.mappingService = mappings;
        this.platformScopeGuard = platformScope;
    }

    /**
     * Lists every category, active or not, with its types.
     *
     * @return categories in filter order.
     */
    @GetMapping
    @Operation(summary = "List notification categories")
    public List<CategoryResponse> list() {
        return categoryService.list().stream().map(CategoryResponse::from).toList();
    }

    /**
     * Creates a category.
     *
     * @param request code, label, position and reason.
     * @param principal admin identity.
     * @param servletRequest current request; the Location is built from its path, so it follows the
     *                       configured base path and never exposes the internal host.
     * @return the created category.
     */
    @PostMapping
    @Operation(summary = "Create a notification category")
    @ApiResponse(responseCode = "201", description = "Category created; Location points to it")
    public ResponseEntity<CategoryResponse> create(@Valid @RequestBody final CreateCategoryRequest request,
                                                   @AuthenticationPrincipal final GatewayPrincipal principal,
                                                   final HttpServletRequest servletRequest) {
        CategoryResponse created = CategoryResponse.from(categoryService.create(
                new NewCategory(request.code(), request.defaultLabel(), request.sortOrder()),
                adminId(principal), request.reason()));
        URI location = UriComponentsBuilder.fromPath(servletRequest.getRequestURI())
                .path("/{code}")
                .buildAndExpand(created.code())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    /**
     * Edits a category.
     *
     * @param code category code.
     * @param request new values and reason.
     * @param principal admin identity.
     * @return the updated category.
     */
    @PatchMapping("/{code}")
    @Operation(summary = "Edit a notification category",
            description = "Changes the label, position or active flag. `OTHER` cannot be disabled.")
    public CategoryResponse update(@PathVariable final String code,
                                   @Valid @RequestBody final UpdateCategoryRequest request,
                                   @AuthenticationPrincipal final GatewayPrincipal principal) {
        return CategoryResponse.from(categoryService.update(code,
                new CategoryEdit(request.defaultLabel(), request.sortOrder(), request.active()),
                adminId(principal), request.reason()));
    }

    /**
     * Deletes a category; its types fall back to {@code OTHER}.
     *
     * @param code category code.
     * @param reason reason recorded in the audit; required.
     * @param principal admin identity.
     * @return empty response.
     */
    @DeleteMapping("/{code}")
    @Operation(summary = "Delete a notification category",
            description = "Its types lose their mapping and show up under `OTHER`. `OTHER` cannot be deleted.")
    @ApiResponse(responseCode = "204", description = "Category deleted")
    public ResponseEntity<Void> delete(@PathVariable final String code,
                                       @RequestParam final String reason,
                                       @AuthenticationPrincipal final GatewayPrincipal principal) {
        categoryService.delete(code, adminId(principal), reason);
        return ResponseEntity.noContent().build();
    }

    /**
     * Lists every type mapping.
     *
     * @return mappings by type.
     */
    @GetMapping("/types")
    @Operation(summary = "List notification type mappings")
    public List<TypeMappingResponse> listMappings() {
        return mappingService.list().stream().map(TypeMappingResponse::from).toList();
    }

    /**
     * Lists the types found in the bell that have no category.
     *
     * @return unmapped types.
     */
    @GetMapping("/types/unmapped")
    @Operation(summary = "List notification types without a category",
            description = "Types stored on bell notifications that have no mapping, so they show up under `OTHER`.")
    public List<String> unmapped() {
        return mappingService.unmappedTypes();
    }

    /**
     * Assigns a type to a category.
     *
     * @param notificationType notification type.
     * @param request target category and reason.
     * @param principal admin identity.
     * @return the stored mapping.
     */
    @PutMapping("/types/{notificationType}")
    @Operation(summary = "Assign a notification type to a category")
    public TypeMappingResponse assign(@PathVariable final String notificationType,
                                      @Valid @RequestBody final AssignTypeRequest request,
                                      @AuthenticationPrincipal final GatewayPrincipal principal) {
        return TypeMappingResponse.from(mappingService.assign(notificationType, request.categoryCode(),
                adminId(principal), request.reason()));
    }

    /**
     * Removes the mapping of a type; it falls back to {@code OTHER}.
     *
     * @param notificationType notification type.
     * @param reason reason recorded in the audit; required.
     * @param principal admin identity.
     * @return empty response.
     */
    @DeleteMapping("/types/{notificationType}")
    @Operation(summary = "Remove the category of a notification type")
    @ApiResponse(responseCode = "204", description = "Mapping removed")
    public ResponseEntity<Void> unassign(@PathVariable final String notificationType,
                                         @RequestParam final String reason,
                                         @AuthenticationPrincipal final GatewayPrincipal principal) {
        mappingService.unassign(notificationType, adminId(principal), reason);
        return ResponseEntity.noContent().build();
    }

    /**
     * Rejects any call carrying an organization context. The category catalog is global, so only a
     * platform account (no {@code X-Organization-Id}) may read or change it, like the trigger
     * catalog. Spring runs this before every handler method of the controller.
     *
     * @param request current request.
     */
    @ModelAttribute
    void requirePlatformScope(final HttpServletRequest request) {
        if (!platformScopeGuard.allows(request)) {
            throw new AccessDeniedException("Global notification categories require a platform account.");
        }
    }

    private static String adminId(final GatewayPrincipal principal) {
        if (principal == null || principal.subjectId() == null || principal.subjectId().isBlank()) {
            throw ApiException.missingUserIdentity();
        }
        return principal.subjectId();
    }
}
