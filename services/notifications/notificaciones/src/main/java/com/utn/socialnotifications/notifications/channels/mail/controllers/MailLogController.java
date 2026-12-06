package com.utn.socialnotifications.notifications.channels.mail.controllers;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailLogResponse;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("${app.api.private-path}/{serviceId}/mailing/logs")
public class MailLogController {

    private final MailLogRepository repository;

    public MailLogController(final MailLogRepository mailLogRepository) {
        this.repository = mailLogRepository;
    }

    @GetMapping("/{eventId}")
    @PreAuthorize("authentication.principal.isService() and hasAuthority('notifications.mail.read')")
    public ResponseEntity<MailLogResponse> findByEventId(@PathVariable final String serviceId,
                                                         @PathVariable final UUID eventId) {
        return repository.findByEventId(eventId)
                .map(MailLogResponse::from)
                .map(ResponseEntity::ok)
                .orElseThrow(() -> ApiException.mailNotFound(eventId));
    }
}
