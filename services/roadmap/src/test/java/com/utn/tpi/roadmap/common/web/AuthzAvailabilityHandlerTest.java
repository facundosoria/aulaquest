package com.utn.tpi.roadmap.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Verifies the controlled response for a Users outage. */
class AuthzAvailabilityHandlerTest {

    @Test
    void returns503WithTheAuthzUnavailableCode() {
        AuthzAvailabilityHandler handler = new AuthzAvailabilityHandler(new RoadmapAuthzErrorResponder());

        ResponseEntity<?> response = handler.unavailable();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isInstanceOfSatisfying(Map.class,
                body -> assertThat(body.get("code")).isEqualTo("AUTHZ_UNAVAILABLE"));
    }
}
