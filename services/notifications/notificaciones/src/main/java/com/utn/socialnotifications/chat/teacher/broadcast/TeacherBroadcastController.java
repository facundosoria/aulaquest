package com.utn.socialnotifications.chat.teacher.broadcast;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller for teacher broadcast messages (L5; Santoro requirement point 4).
 */
@RestController
@RequestMapping({ "${app.chat.api-path:/api/notifications/chat}/teacher/broadcast", "/api/chat/teacher/broadcast" })
@SuppressWarnings("PMD.CommentSize")
public class TeacherBroadcastController {

    /** Broadcast batch service orchestrator. */
    private final BroadcastBatchService broadcastService;

    /**
     * Creates the controller.
     *
     * @param service broadcast batch service.
     */
    public TeacherBroadcastController(final BroadcastBatchService service) {
        this.broadcastService = service;
    }

    /**
     * Broadcasts a 1:1 message to multiple selected students.
     *
     * @param teacherId authenticated teacher identifier.
     * @param organizationId organization context injected by the gateway; absent answers 404.
     * @param request batch payload.
     * @return summary response with delivery status per recipient.
     */
    @PostMapping
    @RequirePermission(value = "notifications.chat-broadcast.write", legacyRoles = {"PROFESSOR", "TEACHER"})
    public ResponseEntity<BroadcastBatchResponse> broadcast(
            @RequestHeader(IdentityHeaders.USER_ID) final UUID teacherId,
            @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false) final UUID organizationId,
            @RequestBody final BroadcastBatchRequest request) {
        if (organizationId == null) {
            throw ApiException.organizationContextRequired();
        }
        final BroadcastBatchResponse response = broadcastService.broadcast(teacherId, request, organizationId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
