package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportStepRequestDto;
import ar.edu.utn.frc.tup.p4.services.CourseImportService;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.beans.factory.annotation.Value;

/**
 * Course JSON import: one transaction in Courses plus the recoverable state of
 * the steps the frontend orchestrator runs in other services.
 */
@RestController
@Tag(name = "Course Imports")
@RequestMapping("${openapi.coursesAndEnrollment.base-path:/api/course}/course-imports")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class CourseImportController {

    /** Query parameter that switches the create to a dry run. */
    private static final String DRY_RUN_PARAM = "dryRun";

    /** The service. */
    private final CourseImportService service;

    /** Whether the course creation runs in the durable queue (default) or synchronously. */
    @Value("${app.course-import.jobs.enabled:true}")
    private boolean asyncCreation;

    /**
     * @param importService import operations
     */
    public CourseImportController(CourseImportService importService) {
        this.service = importService;
    }

    /**
     * Creates the course, or validates it without persisting when {@code dryRun=true}.
     * The body is read raw so size, depth, duplicated keys and credential fields are
     * checked on the JSON exactly as sent.
     * @param body request body, see {@link CourseImportRequestDto}
     * @param dryRun validate only
     * @param request raw request, to refuse a repeated dryRun
     * @return 202 with the queued import, 201/200 for a synchronous deployment or an identical
     *         replay, or 200 with the validation result of a dry run
     */
    @Operation(summary = "Create a course from a canonical JSON document",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(schema = @Schema(implementation = CourseImportRequestDto.class))))
    @RequirePermission(value = "course.cohort-creation.write", legacyRoles = {"GESTOR", "PROFESSOR"})
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CourseImportResponseDto> create(@RequestBody String body,
            @RequestParam(defaultValue = "false") boolean dryRun, HttpServletRequest request) {
        rejectRepeatedDryRun(request);
        if (dryRun) {
            return ResponseEntity.ok(service.validate(body));
        }
        CourseImportService.CreateResult result = asyncCreation ? service.enqueue(body) : service.createImport(body);
        HttpStatus status = result.replayed() ? HttpStatus.OK
                : asyncCreation ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result.response());
    }

    /**
     * Refuses a repeated dryRun: Spring keeps the first value, so
     * {@code dryRun=false&dryRun=true} would create the course.
     * @param request current request
     */
    private static void rejectRepeatedDryRun(HttpServletRequest request) {
        String[] values = request.getParameterValues(DRY_RUN_PARAM);
        if (values != null && values.length > 1) {
            throw CourseImportErrors.of(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_IMPORT_INVALID,
                    "path", DRY_RUN_PARAM, DRY_RUN_PARAM + " must appear at most once");
        }
    }

    /**
     * Lists the imports of a cohort the caller may use; never 403, an inaccessible
     * import is simply left out.
     * @param cohortId cohort identifier
     * @param status optional comma-separated statuses, for example IN_PROGRESS,INCOMPLETE
     * @return imports with the same shape as a single read
     */
    @Operation(summary = "List the course imports of a cohort")
    @RequirePermission(value = "course.cohort.read", legacyRoles = {"GESTOR", "PROFESSOR", "ADMIN"})
    @GetMapping
    public List<CourseImportResponseDto> list(@RequestParam UUID cohortId,
            @RequestParam(required = false) String status) {
        List<String> statuses = status == null ? List.of() : Arrays.stream(status.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).toList();
        return service.list(cohortId, statuses);
    }

    /**
     * @param importId import identifier
     * @return the import with its document, id maps and steps
     */
    @Operation(summary = "Read a course import")
    @RequirePermission(value = "course.cohort.read", legacyRoles = {"GESTOR", "PROFESSOR", "ADMIN"})
    @GetMapping("/{importId}")
    public CourseImportResponseDto get(@PathVariable UUID importId) {
        return service.get(importId);
    }

    /**
     * @param importId import identifier
     * @param stepKey expected step key
     * @param request step result
     * @return the import
     */
    @Operation(summary = "Record the result of an import step")
    @RequirePermission(value = "course.cohort.write", legacyRoles = {"GESTOR", "PROFESSOR"})
    @PutMapping("/{importId}/steps/{stepKey}")
    public CourseImportResponseDto step(@PathVariable UUID importId, @PathVariable String stepKey,
            @RequestBody CourseImportStepRequestDto request) {
        return service.updateStep(importId, stepKey, request);
    }

    /**
     * @param importId import identifier
     * @return the completed import
     */
    @Operation(summary = "Complete a course import")
    @RequirePermission(value = "course.cohort.write", legacyRoles = {"GESTOR", "PROFESSOR"})
    @PostMapping("/{importId}/complete")
    public CourseImportResponseDto complete(@PathVariable UUID importId) {
        return service.complete(importId);
    }
}
