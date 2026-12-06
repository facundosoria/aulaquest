package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.springframework.security.access.prepost.PreAuthorize;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationService;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Controller exposing the ADMIN institutional calibration runs by delegating to
 * the LLM service (T07). No local tables: T07 runs the calibration, computes
 * the errors and decides the verdict; nothing is calculated or sorted here.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/backoffice}/llm")
@RequiredArgsConstructor
public class LlmCalibrationRunController {

    // The bodies are relayed as free objects, so their keys keep the names T07
    // gave them: there is no DTO here to declare snake_case names on.

    /** Application service of the calibration facade. */
    private final LlmCalibrationService calibrationService;

    /**
     * Lists the institutional calibration runs as T07 reports them, one page at
     * a time.
     *
     * @param query page and size, the default size is 10.
     * @return the page envelope, with the runs in the order T07 sent them; empty
     *         content when there are none.
     */
    @GetMapping("/golden-set/runs")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<PageDto<Map<String, Object>>> listRuns(@Valid @ParameterObject PageQueryDto query) {
        return ResponseEntity.ok(calibrationService.getRuns(query));
    }

    /**
     * Asks T07 to start an institutional calibration run. The request has no
     * body: T07 chooses the target model.
     *
     * @param idempotencyKey optional key of the ADMIN request, generated when missing.
     * @return 202 Accepted with the answer of T07: the run is not finished yet.
     */
    @PostMapping("/golden-set/runs")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<Map<String, Object>> startRun(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return ResponseEntity.accepted().body(calibrationService.startRun(idempotencyKey));
    }

    /**
     * Returns one institutional calibration run as T07 reports it.
     *
     * @param runId the run id in T07.
     * @return the run with its errors by dimension.
     */
    @GetMapping("/golden-set/runs/{runId}")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<Map<String, Object>> getRun(@PathVariable("runId") UUID runId) {
        return ResponseEntity.ok(calibrationService.getRun(runId));
    }
}
