package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.InventoryDtos.InventoryView;
import com.utn.tpi.roadmap.services.InventoryService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Inventario del alumno (HU-35). Solo STUDENT y solo el propio: el
 * alumno sale del {@code X-User-Id} que puso el Gateway, nunca de la URL.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Inventory")
public class InventoryController {

    /** Proxy de inventario con caché y degradación. */
    private final InventoryService inventoryService;

    /**
     * T-35.1: vidas, saldo e ítems del alumno en el curso. Si Accounting no
     * responde devuelve el último dato conocido con {@code stale=true} y aviso.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId X-User-Id que puso el Gateway
     * @return el inventario del alumno
     */
    @GetMapping("/courses/{courseId}/inventory")
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public InventoryView inventory(@PathVariable("courseId") UUID courseCohortId,
                                   @AuthenticationPrincipal UUID studentId) {
        return inventoryService.inventoryFor(courseCohortId, studentId);
    }
}
