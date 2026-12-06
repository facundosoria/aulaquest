package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.job.JwksRefreshJob;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JWKS job status. Requires authentication (layer 1 = authenticated, no MS
 * scope): it is the micro's own observability, not a business endpoint.
 *
 * <p>Verification: {@code GET ${app.api.private-path}/jwks-status} responds
 * {@code {"result":"ok","keys":N,"kids":[...]}}.</p>
 */
@RestController
public class JwksStatusController {

    /**
     * Identifier used to name this service in the response payload.
     */
    private static final String SERVICE_ID = "market-service";

    /**
     * The JWKS canary job whose status is exposed.
     */
    private final JwksRefreshJob job;

    /**
     * Wires the JWKS canary job.
     *
     * @param jwksRefreshJob the JWKS refresh job
     */
    public JwksStatusController(JwksRefreshJob jwksRefreshJob) {
        this.job = jwksRefreshJob;
    }

    /**
     * Returns the latest known JWKS canary status.
     *
     * @return a map describing the last refresh outcome
     */
    @Operation(summary = "JWKS Status", responses = @ApiResponse(
            responseCode = "200",
            content = @Content(
                    mediaType = "application/json",
                    examples = @ExampleObject(value = "{\"service\": \"market-service\", \"result\": \"ok\", "
                            + "\"keys\": 2, \"kids\": [\"key-1\", "
                            + "\"key-2\"], \"updated_at\": \"2026-10-05T13:00:00\"}"))))
    @GetMapping("${app.api.private-path}/jwks-status")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> status() {
        JwksRefreshJob.Status s = job.status();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("service", SERVICE_ID);
        r.put("result", s.result());
        r.put("keys", s.keyCount());
        r.put("kids", s.kids());
        r.put("updated_at", s.updatedAt());
        return r;
    }
}
