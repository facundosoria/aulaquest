package com.utn.socialnotifications.notifications.channels.mail.controllers;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.channels.mail.core.MailBounceService;
import com.utn.socialnotifications.notifications.channels.mail.core.MailBounceService.BounceResult;
import com.utn.socialnotifications.notifications.channels.mail.dto.BounceReport;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("${app.api.private-path}/mailing/bounces")
public class MailBounceController {

    private final MailBounceService bounceService;

    public MailBounceController(final MailBounceService service) {
        this.bounceService = service;
    }

    @PostMapping
    @PreAuthorize("authentication.principal.isService() and hasAuthority('notifications.mail.read')")
    public ResponseEntity<Void> receive(@RequestBody final BounceReport report) {
        if (report == null || report.kind() == null) {
            throw ApiException.invalidBounceReport();
        }
        BounceResult result = bounceService.record(report);
        if (result == BounceResult.RECORDED) {
            return ResponseEntity.ok().build();
        }
        return ResponseEntity.accepted().build();
    }
}
