package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.springframework.security.access.prepost.PreAuthorize;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.ActiveModelCalibrationDto;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmActiveCalibrationService;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller exposing the calibration status of the active evaluator model
 * (HU07) to the ADMIN: the last run of T07 next to the PAR-14 tolerance.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/backoffice}/llm")
@RequiredArgsConstructor
public class LlmActiveCalibrationController {

    /** Use case of the calibration indicator. */
    private final LlmActiveCalibrationService activeCalibrationService;

    /**
     * Returns the calibration status of the active evaluator model.
     *
     * @return 200 with the model, its most recent run (null when it never
     *         ran) and PAR-14; 204 No Content when T07 has no active model:
     *         a valid state, not an error.
     */
    @GetMapping("/models/active/calibration")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.LLM_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<ActiveModelCalibrationDto> getActiveModelCalibration() {
        return activeCalibrationService.getActiveModelCalibration()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }
}
