package com.utn.socialnotifications.notifications.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public probe used by the platform gateway to verify routing.
 */
@RestController
@RequestMapping("${app.api.public-path}")
public final class PublicNotificationProbeController {

    /**
     * Returns a static successful response.
     *
     * @return pong response.
     */
    @GetMapping("/ping")
    public ResponseEntity<String> ping() {
        return ResponseEntity.ok("pong");
    }
}
