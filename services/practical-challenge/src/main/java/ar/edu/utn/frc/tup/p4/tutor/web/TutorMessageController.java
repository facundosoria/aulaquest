package ar.edu.utn.frc.tup.p4.tutor.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorMessageService;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMaterialsResponse;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMessageRequest;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMessageResponse;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorSessionResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Private API used by a student to interact with the tutor of an attempt.
 */
@Tag(name = "AI Tutor", description = "AI tutor interaction endpoints for attempts")
@RestController
@RequestMapping("${app.api.private-path}/attempts/{attemptId}/tutor")
@RequiredArgsConstructor
public class TutorMessageController {

    /** Shared annotation text. */
    private static final String STUDENT = "STUDENT";
    /** Shared annotation text. */
    private static final String NOT_OWNER = "Caller does not own the attempt";
    /** Shared annotation text. */
    private static final String NOT_FOUND_TEXT = "Attempt not found";
    /** Shared annotation text. */
    private static final String NOT_FOUND = "404";
    /** Shared annotation text. */
    private static final String FORBIDDEN = "403";
    /** Shared annotation text. */
    private static final String OK = "200";

    /**
     * Tutor message use case.
     */
    private final TutorMessageService service;

    /**
     * Retrieves the initialized tutor conversation session of an attempt.
     * @param attemptId the attempt identifier
     * @param callerId the student identifier supplied by the gateway
     * @return the tutor session response
     */
    @Operation(
            summary = "Get tutor conversation session",
            description = "Retrieves the initialized tutor session for an active attempt")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK,
                    description = "Tutor session retrieved",
                    content = @Content(schema = @Schema(implementation = TutorSessionResponse.class))),
            @ApiResponse(
                    responseCode = FORBIDDEN,
                    description = NOT_OWNER,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = NOT_FOUND,
                    description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "409",
                    description = "Tutor session not initialized",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.tutor.read", legacyRoles = {STUDENT})
    @GetMapping("/session")
    public TutorSessionResponse getSession(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.getSession(attemptId, callerId);
    }

    /**
     * Creates or retrieves the tutor conversation session of an attempt.
     * @param attemptId the attempt identifier
     * @param callerId the student identifier supplied by the gateway
     * @return the tutor session response
     */
    @Operation(
            summary = "Create or get tutor session",
            description = "Initializes or idempotently retrieves the tutor session for an attempt")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK,
                    description = "Tutor session ready",
                    content = @Content(schema = @Schema(implementation = TutorSessionResponse.class))),
            @ApiResponse(
                    responseCode = FORBIDDEN,
                    description = NOT_OWNER,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = NOT_FOUND,
                    description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "409",
                    description = "Attempt already submitted",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.tutor.write", legacyRoles = {STUDENT})
    @PostMapping("/session")
    public TutorSessionResponse createSession(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.createOrGetSession(attemptId, callerId);
    }

    /**
     * Lists the material the learner can pick for the tutor of an attempt.
     * @param attemptId the attempt identifier
     * @param courseSectionId optional section uuid; the attempt's own wins
     * @param callerId the student identifier supplied by the gateway
     * @return the selectable documents
     */
    @Operation(
            summary = "List selectable tutor material",
            description = "Lists the course documents the learner can pick as tutor material; send the picked ids "
                    + "as document_ids in every message")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK,
                    description = "Material listed",
                    content = @Content(schema = @Schema(implementation = TutorMaterialsResponse.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "course_section_id is not a uuid",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = FORBIDDEN,
                    description = NOT_OWNER,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = NOT_FOUND,
                    description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "502",
                    description = "Tutor service unavailable",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.tutor.read", legacyRoles = {STUDENT})
    @GetMapping("/materials")
    public TutorMaterialsResponse listMaterials(@PathVariable String attemptId,
            @RequestParam(name = "course_section_id", required = false) String courseSectionId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return new TutorMaterialsResponse(service.listMaterials(attemptId, callerId, courseSectionId));
    }

    /**
     * Sends a question to the tutor associated with an active attempt.
     * @param attemptId the attempt identifier
     * @param request the validated message body
     * @param acceptLanguage optional preferred language header from client
     * @param callerId the student identifier supplied by the gateway
     * @return the tutor response
     */
    @Operation(
            summary = "Send question to AI tutor",
            description = "Sends the current student question to the AI tutor of an attempt")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK,
                    description = "Tutor response generated",
                    content = @Content(schema = @Schema(implementation = TutorMessageResponse.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Invalid message payload",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "422",
                    description = "document_ids is empty, over 100 ids or none is available to the learner",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = FORBIDDEN,
                    description = NOT_OWNER,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = NOT_FOUND,
                    description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "409",
                    description = "Attempt submitted or session not initialized",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "502",
                    description = "Tutor service unavailable",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.tutor.write", legacyRoles = {STUDENT})
    @PostMapping("/messages")
    public TutorMessageResponse sendMessage(@PathVariable String attemptId,
            @Valid @RequestBody TutorMessageRequest request,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        TutorMessage message = service.sendMessage(attemptId, callerId, request.content(), acceptLanguage,
                request.documentIds());
        return TutorMessageResponse.from(message);
    }
}
