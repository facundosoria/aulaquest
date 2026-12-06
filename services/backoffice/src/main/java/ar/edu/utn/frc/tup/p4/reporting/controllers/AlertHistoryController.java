package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertHistoryPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertSummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;

/** Additive endpoints: existing array contracts remain unchanged. */
@RestController
@RequiredArgsConstructor
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports/alerts", "/api/reports/alerts"})
public class AlertHistoryController {
    /** Scoped, read-only history queries. */
    private final AlertHistoryService history;

    /**
     * Reads the visible threshold alert window.
     * @param query page, size, filters and optional sort
     * @return matching window
     */
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/page")
    @RequirePermission(value = BackofficePermissions.ALERT_HISTORY_READ, legacyRoles = {LegacyRoles.ADMIN})
    @Operation(summary = "Page alert history (backoffice.alert-history.read)",
            description = "Whole-history window of the threshold alerts. sort is indicator, status, "
                    + "current_value, triggered_at or notified_at with an optional ,asc or ,desc, case "
                    + "ignored; it orders the whole result before paging, then by triggered_at desc and id "
                    + "desc. indicator and status order by the stored code, and never notified rows go last "
                    + "ascending and first descending. Without sort: status, then newest first. Another field or "
                    + "direction answers 400. indicator (optional, the stored code such as FAILURE_RATE) keeps "
                    + "only the alerts of that exact indicator, together with the other filters and independent "
                    + "of q; blank applies no filter and an unknown code answers 400.")
    public AlertPageDto<AlertResponseDto> alerts(@Valid @ModelAttribute final AlertHistoryPageQueryDto query) {
        return history.alerts(query);
    }

    /**
     * Reads the visible manual alert window.
     * @param query page, size, optional course and optional sort
     * @return matching window
     */
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/manual/page")
    @RequirePermission(value = BackofficePermissions.ALERT_HISTORY_READ, legacyRoles = {LegacyRoles.ADMIN})
    @Operation(summary = "Page manual alert history (backoffice.alert-history.read)",
            description = "Whole-history window of the manual alerts. sort is title, notices_count or "
                    + "created_at with an optional ,asc or ,desc, case ignored; it orders the whole result "
                    + "before paging, then by created_at desc and id desc. Without sort: newest first. "
                    + "Another field or direction answers 400.")
    public AlertPageDto<ManualAlertResponseDto> manual(@Valid @ModelAttribute final ManualAlertPageQueryDto query) {
        return history.manual(query);
    }

    /**
     * Reads counters for the alert panel.
     * @return active and manual alert counts
     */
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/summary")
    @RequirePermission(value = BackofficePermissions.ALERT_HISTORY_READ, legacyRoles = {LegacyRoles.ADMIN})
    @Operation(summary = "Count alert panel badges (backoffice.alert-history.read)")
    public AlertSummaryDto summary() {
        return history.summary();
    }
}
