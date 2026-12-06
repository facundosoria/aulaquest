package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityFilter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityQueryService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityView;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitPage;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileValidationException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.PaginatedResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.PaginationResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitActivityChangeResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitActivityResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only history of the caller's credentials and groups in the current
 * organization, with action, outcome and optional time filters.
 */
@Tag(name = "Teacher Git profile", description = "Personal, organization-scoped teacher Git credentials")
@RestController
@RequestMapping("${app.api.private-path}/git-local/activity")
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitActivityController {

    /** Query members accepted by the history list. */
    private static final Set<String> LIST_MEMBERS = Set.of("authorization_id", "group_id", "action", "outcome",
            "from", "to", "page", "page_size");

    /** Default page size of the contract. */
    private static final int DEFAULT_PAGE_SIZE = 8;

    /** Read permission of the teacher Git authorizations. */
    private static final String READ_PERMISSION = "practical-challenge.git-authorization.read";

    /** History use cases. */
    private final TeacherGitActivityQueryService service;

    /**
     * Creates the controller.
     * @param queryService history use cases
     */
    public TeacherGitActivityController(TeacherGitActivityQueryService queryService) {
        this.service = queryService;
    }

    /**
     * Pages the history of the caller.
     * @param params every query member
     * @param authentication the authenticated professor
     * @return the page envelope
     */
    @Operation(summary = "List the credential history of the caller")
    @RequirePerson
    @RequirePermission(value = READ_PERMISSION, legacyRoles = {"PROFESSOR"})
    @GetMapping
    public ResponseEntity<PaginatedResponse<TeacherGitActivityResponse>> list(
            @RequestParam Map<String, String> params,
            @Parameter(hidden = true) Authentication authentication) {
        requireOnly(params);
        Instant from = instantMember(params, "from");
        Instant to = instantMember(params, "to");
        if (from != null && to != null && from.isAfter(to)) {
            throw new TeacherGitProfileValidationException("from", "from must not be after to");
        }
        TeacherGitActivityFilter filter = new TeacherGitActivityFilter(uuidMember(params, "authorization_id"),
                uuidMember(params, "group_id"), actionMember(params), outcomeMember(params), from, to,
                intMember(params, "page", 0), intMember(params, "page_size", DEFAULT_PAGE_SIZE));
        TeacherGitPage<TeacherGitActivityView> page = service.list(authentication.getName(), filter);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(PaginatedResponse.of(page.items().stream().map(TeacherGitActivityController::toResponse)
                        .toList(), new PaginationResponse(page.page(), page.pageSize(), page.totalItems(),
                                page.totalPages()), Instant.now()));
    }

    private static TeacherGitActivityResponse toResponse(TeacherGitActivityView view) {
        return new TeacherGitActivityResponse(view.eventId(), view.occurredAt(), view.authorizationId(),
                view.deviceLabel(), view.challengeId(), view.groupId(), view.groupName(),
                view.action().name(), view.outcome().name(),
                view.reasonCode() == null ? null : view.reasonCode().name(),
                view.changes().stream().map(change -> new TeacherGitActivityChangeResponse(change.field(),
                        change.oldValue(), change.newValue())).toList());
    }

    private static void requireOnly(Map<String, String> params) {
        for (String key : params.keySet()) {
            if (!LIST_MEMBERS.contains(key)) {
                throw new TeacherGitProfileValidationException(key, "unknown query member");
            }
        }
    }

    private static UUID uuidMember(Map<String, String> params, String name) {
        String value = params.get(name);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException malformed) {
            throw new TeacherGitProfileValidationException(name, name + " must be a UUID", malformed);
        }
    }

    private static Instant instantMember(Map<String, String> params, String name) {
        String value = params.get(name);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException malformed) {
            throw new TeacherGitProfileValidationException(name, name + " must be an RFC3339 UTC instant", malformed);
        }
    }

    private static TeacherGitActivityAction actionMember(Map<String, String> params) {
        String value = params.get("action");
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            TeacherGitActivityAction action = TeacherGitActivityAction.valueOf(value.trim());
            if (action == TeacherGitActivityAction.GROUP_RENAMED || action == TeacherGitActivityAction.GROUP_DELETED) {
                throw new IllegalArgumentException("hidden action");
            }
            return action;
        } catch (IllegalArgumentException unknown) {
            throw new TeacherGitProfileValidationException("action", "unknown action", unknown);
        }
    }

    private static TeacherGitActivityOutcome outcomeMember(Map<String, String> params) {
        String value = params.get("outcome");
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return TeacherGitActivityOutcome.valueOf(value.trim());
        } catch (IllegalArgumentException unknown) {
            throw new TeacherGitProfileValidationException("outcome", "unknown outcome", unknown);
        }
    }

    private static int intMember(Map<String, String> params, String name, int defaultValue) {
        String value = params.get(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException malformed) {
            throw new TeacherGitProfileValidationException(name, name + " must be an integer", malformed);
        }
    }
}
