package ar.edu.utn.frc.tup.p4.platform.diagnostics;

import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.platform.job.dto.JwksStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes the status of the JWKS verification job.
 */
@RestController
@Tag(name = "Diagnostics", description = "Endpoints for Gateway integration diagnostics")
public class JwksStatusController {

    /** Identifier of this service in Eureka. */
    private static final String SERVICE_ID = "engine-challenge-service";

    /** Injected JWKS refresh background job. */
    private final JwksRefreshJob job;

    /**
     * Creates the JWKS status controller.
     *
     * @param configuredJob JWKS refresh job
     */
    public JwksStatusController(JwksRefreshJob configuredJob) {
        this.job = configuredJob;
    }

    /**
     * Returns the current status of JWKS key resolution.
     *
     * @return map with status details
     */
    @GetMapping("${app.api.private-path}/jwks-status")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Check JWKS reachability status")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Status retrieved successfully"),
            @ApiResponse(responseCode = "401", description = "Not authenticated")
    })
    public Map<String, Object> status() {
        JwksStatus s = job.status();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("service", SERVICE_ID);
        r.put("result", s.result());
        r.put("keys", s.keyCount());
        r.put("kids", s.kids());
        r.put("updated_at", s.updatedAt());
        return r;
    }
}
