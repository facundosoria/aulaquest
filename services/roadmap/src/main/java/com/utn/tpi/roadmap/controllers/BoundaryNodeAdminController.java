package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.BoundaryNodeDtos.BackfillReport;
import com.utn.tpi.roadmap.services.BoundaryNodeBackfill;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Inicio y fin de las unidades que ya existían (HU-64, T-64.3). Recorre todos
 * los roadmaps: sólo lo corre el ADMIN, una vez por entorno.
 */
@RestController
@RequestMapping("${app.api.private-path}/admin/boundary-nodes")
@RequiredArgsConstructor
@Tag(name = "Boundary nodes admin")
public class BoundaryNodeAdminController {


    /** Completa el inicio y el fin. */
    private final BoundaryNodeBackfill boundaryBackfill;

    /**
     * Agrega «Bienvenidos» y «Felicitaciones» a cada unidad que no los tenga.
     *
     * @return el reporte de la pasada
     */
    @PostMapping("/backfill")
    @RequirePermission(value = "roadmap.maintenance.write", legacyRoles = {"ADMIN"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Completar inicio y fin de las unidades existentes",
            description = "Agrega START («Bienvenidos») y END («Felicitaciones») a cada unidad vigente que no los "
                    + "tenga, sin crear aristas: se conectan solos. Vuelve a crear también los que un profesor "
                    + "haya borrado, así que conviene correrlo sólo una vez por entorno. 403 si no es ADMIN.")
    public BackfillReport backfill() {
        return boundaryBackfill.backfill();
    }
}
