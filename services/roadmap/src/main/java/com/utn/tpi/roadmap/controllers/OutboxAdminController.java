package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.OutboxAdminDtos.OutboxRetryReport;
import com.utn.tpi.roadmap.events.outbox.OutboxClaimService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Redrive manual de eventos outbox agotados (FAILED). Sólo el ADMIN puede
 * devolverlos a PENDING para que el poller los reintente; la DLT conserva
 * el payload original de cada intento agotado.
 */
@RestController
@RequestMapping("${app.api.private-path}/admin/outbox")
@RequiredArgsConstructor
@Tag(name = "Outbox admin")
public class OutboxAdminController {

    /** Servicio de reclamo y redrive del outbox. */
    private final OutboxClaimService outboxClaimService;

    /**
     * Resetea un evento FAILED a PENDING, limpiando lock, error y backoff.
     *
     * @param eventId identificador del evento
     * @return cantidad de eventos redirigidos (1)
     */
    @PostMapping("/{eventId}/retry")
    @RequirePermission(value = "roadmap.maintenance.write", legacyRoles = {Roles.ADMIN})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Reintentar un evento outbox fallido",
            description = "Resetea el evento FAILED a PENDING, limpia lock, last_error y backoff, y reinicia "
                    + "attempts. 409 outbox.not-redrivable si no existe o no está FAILED; 403 si no es ADMIN.")
    public OutboxRetryReport retry(@PathVariable UUID eventId) {
        int redriven = outboxClaimService.redrive(eventId);
        if (redriven == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "outbox.not-redrivable", eventId);
        }
        return new OutboxRetryReport(redriven);
    }

    /**
     * Resetea todos los eventos FAILED a PENDING.
     *
     * @return cantidad de eventos redirigidos
     */
    @PostMapping("/retry-failed")
    @RequirePermission(value = "roadmap.maintenance.write", legacyRoles = {Roles.ADMIN})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Reintentar todos los eventos outbox fallidos",
            description = "Resetea todos los eventos FAILED a PENDING, limpia lock, last_error y backoff, y "
                    + "reinicia attempts. 403 si no es ADMIN.")
    public OutboxRetryReport retryFailed() {
        return new OutboxRetryReport(outboxClaimService.redriveAllFailed());
    }
}
