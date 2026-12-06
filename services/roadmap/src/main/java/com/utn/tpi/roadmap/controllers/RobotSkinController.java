package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.RoadmapServiceScopes;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.RobotSkinDtos.EquipRobotSkinRequest;
import com.utn.tpi.roadmap.dtos.RobotSkinDtos.RobotSkinView;
import com.utn.tpi.roadmap.models.RobotSkin;
import com.utn.tpi.roadmap.services.RobotSkinService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Skin del robot del alumno. Las rutas por {@code {studentId}} son solo de servicio
 * (Practical las llama con token técnico) y {@code SecurityConfig} las cierra a las
 * personas; la ruta {@code me} es del propio alumno. La organización sale siempre
 * del token, nunca del body.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Robot skin")
@SuppressWarnings("PMD.CommentSize")
public class RobotSkinController {

    /** Permission to read the equipped robot skin (service only). */
    private static final String PERMISSION_ROBOT_SKIN_READ = "roadmap.robot-skin.read";

    /** Permission to equip a robot skin. */
    private static final String PERMISSION_ROBOT_SKIN_WRITE = "roadmap.robot-skin.write";

    /** Reglas de equipado y lectura. */
    private final RobotSkinService robotSkins;

    /**
     * Skin equipada de un alumno, para un servicio con el scope de lectura.
     * @param studentId alumno consultado
     * @return skin y variante; azul/A si no hay avatar guardado
     */
    @GetMapping("/students/{studentId}/robot-skin")
    @RequirePermission(value = PERMISSION_ROBOT_SKIN_READ, serviceScopes = RoadmapServiceScopes.ROBOT_SKIN_READ)
    @Operation(summary = "Skin del robot equipada por un alumno (servicio)",
            description = "Solo servicio con scope roadmap.robot-skins.read. Sin avatar guardado responde "
                    + "ROBOT_SKIN_BLUE / A. No depende de que la mascota sea el robot.")
    public RobotSkinView equippedOf(@PathVariable UUID studentId) {
        return view(robotSkins.equippedOf(studentId));
    }

    /**
     * Equipa una skin a un alumno, para un servicio con el scope de escritura.
     * @param studentId alumno que equipa
     * @param request skin pedida
     * @return la skin equipada
     */
    @PutMapping("/students/{studentId}/robot-skin")
    @RequirePermission(value = PERMISSION_ROBOT_SKIN_WRITE, serviceScopes = RoadmapServiceScopes.ROBOT_SKIN_WRITE)
    @Operation(summary = "Equipar una skin del robot a un alumno (servicio)",
            description = "Solo servicio con scope roadmap.robot-skins.write. Equipa la azul siempre; las demás "
                    + "solo si Market confirma la posesión. 403 robot-skin-not-owned, 400 skin desconocida, "
                    + "503 si Market no responde (no se equipa nada).")
    public RobotSkinView equipFor(@PathVariable UUID studentId, @Valid @RequestBody EquipRobotSkinRequest request) {
        return view(robotSkins.equip(studentId, request.skinId()));
    }

    /**
     * Equipa una skin al propio alumno.
     * @param studentId X-User-Id que puso el Gateway
     * @param request skin pedida
     * @return la skin equipada
     */
    @PutMapping("/students/me/robot-skin")
    @RequirePermission(value = PERMISSION_ROBOT_SKIN_WRITE, legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Equipar una skin del robot al alumno autenticado",
            description = "Mismo comportamiento que la ruta de servicio, con el alumno del Gateway.")
    public RobotSkinView equipMine(@AuthenticationPrincipal UUID studentId,
                                   @Valid @RequestBody EquipRobotSkinRequest request) {
        return view(robotSkins.equip(studentId, request.skinId()));
    }

    private static RobotSkinView view(RobotSkin skin) {
        return new RobotSkinView(skin.skinId(), skin.toVariant());
    }
}
