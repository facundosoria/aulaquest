package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.GraphReport;
import com.utn.tpi.roadmap.graph.sync.GraphReconciliation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reconstrucción y reconciliación de Neo4j desde Postgres (HT-18, T-18.2,
 * DEC-021). Recorren todos los roadmaps: sólo las corre el ADMIN.
 */
@RestController
@RequestMapping("${app.api.private-path}/admin/graph")
@RequiredArgsConstructor
@Tag(name = "Graph admin")
public class GraphAdminController {


    /** Errores comunes de las dos rutas, para OpenAPI. */
    private static final String ERRORS = " 503 graph.unavailable si Neo4j no responde; 409 graph.pass-running"
            + " si ya hay una pasada en curso; 403 si no es ADMIN.";

    /** Reconstrucción y reconciliación. */
    private final GraphReconciliation reconciliation;

    /**
     * Copia todos los roadmaps a Neo4j y compara cada uno.
     *
     * @return el reporte de la pasada
     */
    @PostMapping("/rebuild")
    @RequirePermission(value = "roadmap.maintenance.write", legacyRoles = {"ADMIN"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Reconstruir Neo4j desde Postgres",
            description = "Copia todos los roadmaps con el proyector, también los dados de baja (quedan con baja "
                    + "lógica), y compara cada uno: unidades y nodos por id, grupos de reglas y relaciones con tipo "
                    + "por cantidad. Un roadmap que falla se reporta y no corta la pasada." + ERRORS)
    public GraphReport rebuild() {
        return reconciliation.rebuildAll();
    }

    /**
     * Compara las dos bases sin copiar y vuelve a marcar lo que difiera.
     *
     * @return el reporte, con los roadmaps marcados otra vez
     */
    @PostMapping("/reconcile")
    @RequirePermission(value = "roadmap.maintenance.write", legacyRoles = {"ADMIN"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Reconciliar Neo4j con Postgres",
            description = "Compara todos los roadmaps vigentes y marca en graph_sync_pending los que difieran, "
                    + "para que el respaldo los vuelva a copiar. No copia nada en el momento." + ERRORS)
    public GraphReport reconcile() {
        return reconciliation.reconcile();
    }
}
