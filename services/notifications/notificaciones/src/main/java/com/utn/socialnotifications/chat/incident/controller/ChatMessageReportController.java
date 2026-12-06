package com.utn.socialnotifications.chat.incident.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.security.MissingUserIdentityException;
import com.utn.socialnotifications.chat.incident.dto.ReportMessageRequest;
import com.utn.socialnotifications.chat.incident.dto.ReportMessageResponse;
import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.service.ReportMessageUseCase;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for reporting chat messages (HU 5/3 - T03, RF-CHT-14).
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@Tag(name = "Chat Message Reports", description = "Endpoints for reporting chat messages and triggering exception retention")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class ChatMessageReportController {

    /** Use case coordinating message reporting and exception retention. */
    private final ReportMessageUseCase reportMessageUseCase;

    /**
     * Constructs the controller with required dependencies.
     *
     * @param useCase report message use case.
     */
    @Autowired
    public ChatMessageReportController(final ReportMessageUseCase useCase) {
        this.reportMessageUseCase = Objects.requireNonNull(useCase, "useCase must not be null");
    }

    /**
     * Submits a report for a chat message by an active channel member.
     *
     * @param messageId unique message identifier.
     * @param request report payload containing reason and optional comment.
     * @param userIdHeader gateway identity header.
     * @return summary response preserving reporter anonymity.
     */
    @PostMapping("/messages/{messageId}/report")
    @Operation(summary = "Report a chat message")
    @ApiResponse(responseCode = "201", description = "Message reported successfully and incident opened")
    @ApiResponse(responseCode = "400", description = "Invalid payload or user attempted to report their own message")
    @ApiResponse(responseCode = "401", description = "Missing or unresolvable caller identity")
    @ApiResponse(responseCode = "403", description = "Caller is not an active member of the channel")
    @ApiResponse(responseCode = "404", description = "Message not found")
    @ApiResponse(responseCode = "429", description = "Rate limit exceeded for reporting messages")
    public ResponseEntity<ReportMessageResponse> reportMessage(
            @PathVariable("messageId") final UUID messageId,
            @Valid @RequestBody final ReportMessageRequest request,
            @RequestHeader(value = IdentityHeaders.USER_ID, required = false) final String userIdHeader) {
        final UUID reporterId = resolveUserId(userIdHeader);
        final ChatIncident incident = reportMessageUseCase.report(messageId, reporterId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ReportMessageResponse.from(incident));
    }

    private UUID resolveUserId(final String userIdHeader) {
        if (userIdHeader != null && !userIdHeader.isBlank()) {
            try {
                return UUID.fromString(userIdHeader.trim());
            } catch (IllegalArgumentException ex) {
                throw new MissingUserIdentityException("Invalid X-User-Id format.", ex);
            }
        }

        throw new MissingUserIdentityException("Missing or unresolvable user identity header");
    }
}
