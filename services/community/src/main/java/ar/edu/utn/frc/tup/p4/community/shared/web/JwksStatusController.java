package ar.edu.utn.frc.tup.p4.community.shared.web;

import ar.edu.utn.frc.tup.p4.community.shared.security.JwksRefreshJob;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * JWKS job status. Needs an authenticated caller but no MS scope: it is the
 * service's own observability, not a business endpoint.
 */
@RestController
public class JwksStatusController {

    /** Job whose status is exposed. */
    private final JwksRefreshJob job;

    /**
     * Creates the controller.
     * @param refreshJob JWKS refresh job
     */
    public JwksStatusController(final JwksRefreshJob refreshJob) {
        this.job = refreshJob;
    }

    /**
     * Reports the last JWKS refresh.
     * @return service name, result, key count, kids and last update
     */
    @GetMapping("${app.api.private-path}/jwks-status")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> status() {
        final JwksRefreshJob.Status s = job.status();
        final Map<String, Object> r = new LinkedHashMap<>();
        r.put("service", "community-service");
        r.put("result", s.result());
        r.put("keys", s.keyCount());
        r.put("kids", s.kids());
        r.put("updatedAt", s.updatedAt());
        return r;
    }
}
