package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.springframework.security.access.prepost.PreAuthorize;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationService;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Controller exposing the ADMIN institutional calibration profile (golden set
 * and rubric) by delegating to the LLM service (T07). Read only: no local
 * tables, no cases loaded and no error calculated here.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/backoffice}/llm")
@RequiredArgsConstructor
public class LlmCalibrationProfileController {

    /** Application service of the calibration facade. */
    private final LlmCalibrationService calibrationService;

    /**
     * Returns the institutional calibration profile as T07 reports it.
     *
     * @return the profile, or 204 No Content when T07 has none configured: not
     *         having a profile yet is a valid state, not an error.
     */
    @GetMapping("/golden-set/profile")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<Map<String, Object>> getProfile() {
        return calibrationService.getInstitutionalProfile()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }
}
