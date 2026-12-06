package ar.edu.utn.frc.tup.p4.web;

import ar.edu.utn.frc.tup.p4.job.JwksRefreshJob;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JWKS job status (rev 11). Requires authentication: it is
 * observability of this microservice, not a business endpoint.
 * Verification: `GET ${app.api.private-path}/jwks-status`.
 */
@RestController
public class JwksStatusController {

    /**
     * Job whose status is exposed.
     */
    private final JwksRefreshJob job;

    /**
     * Creates the controller with the JWKS job.
     * @param jwksJob well-known refresh job
     */
    public JwksStatusController(JwksRefreshJob jwksJob) {
        this.job = jwksJob;
    }

    /**
     * Returns the last JWKS status.
     * @return result, key count and kids
     */
    @GetMapping("${app.api.private-path}/jwks-status")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> status() {
        JwksRefreshJob.Status jobStatus = job.status();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("service", "practical-challenge-service");
        response.put("result", jobStatus.result());
        response.put("keys", jobStatus.count());
        response.put("kids", jobStatus.kids());
        response.put("updated_at", jobStatus.updatedAt());
        return response;
    }
}
