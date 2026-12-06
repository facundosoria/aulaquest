package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.robotskin.RobotSkinsOwnedDto;
import ar.edu.utn.frc.tup.p4.services.RobotSkinService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Ownership of the robot skins: the student reads their own, and a service
 * (Roadmap, when it checks an equip request) reads any student's, in the
 * organization of its signed token.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/students")
@RequiredArgsConstructor
@Tag(name = "Robot Skins", description = "Robot skins a student owns")
public class RobotSkinController {

    /**
     * Swagger description of the 401 response (no gateway identity).
     */
    private static final String NOT_AUTHENTICATED_DESCRIPTION = "La petición no trae identidad validada por el Gateway";

    /**
     * Service answering the ownership queries.
     */
    private final RobotSkinService robotSkinService;

    /**
     * Lists the paid robot skins the authenticated student owns.
     *
     * @param userId requesting student id from the Gateway
     * @param organizationId organization of the caller, from the gateway
     * @return the owned skins; the free blue skin never appears
     */
    @Operation(
            summary = "Consultar mis skins del robot",
            description = "Devuelve las skins de pago del robot que posee el alumno autenticado: las de una orden "
                    + "confirmada en cualquier curso de la organización, sin importar el estado del curso. "
                    + "La skin azul (gratuita) nunca aparece."
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Skins poseídas",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = RobotSkinsOwnedDto.class))),
            @ApiResponse(responseCode = "401", description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF)))
    })
    @RequirePermission(value = MarketPermissions.ORDER_READ, legacyRoles = {"STUDENT"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping(value = "/me/robot-skins", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RobotSkinsOwnedDto> getMyRobotSkins(
            @Parameter(description = "ID del usuario inyectado por el API Gateway", required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId) {
        return ResponseEntity.ok(new RobotSkinsOwnedDto(robotSkinService.ownedSkins(organizationId, userId)));
    }

    /**
     * Lists the paid robot skins a student owns, for a service. Only a
     * service holding the {@code market.robot-skins.read} scope may call it:
     * a person never holds that authority, so nobody can read another
     * student's skins through here.
     *
     * @param studentId student whose skins are read
     * @param organizationId organization of the caller (signed service token)
     * @return the owned skins; the free blue skin never appears
     */
    @Operation(
            summary = "Consultar las skins del robot de un alumno (servicio)",
            description = "Igual que la consulta propia, pero para un servicio con el scope "
                    + "market.robot-skins.read; la organización sale del token de servicio firmado. "
                    + "Una persona no puede usarla."
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Skins poseídas",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = RobotSkinsOwnedDto.class))),
            @ApiResponse(responseCode = "401", description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "El llamador no es un servicio con el scope "
                    + "market.robot-skins.read",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF)))
    })
    @PreAuthorize("hasAuthority('" + MarketServiceScopes.ROBOT_SKINS_READ + "')")
    @GetMapping(value = "/{studentId}/robot-skins", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RobotSkinsOwnedDto> getStudentRobotSkins(
            @Parameter(description = "Alumno cuyas skins se consultan", required = true, example = "42")
            @PathVariable String studentId,
            @CallerOrganization UUID organizationId) {
        return ResponseEntity.ok(new RobotSkinsOwnedDto(robotSkinService.ownedSkins(organizationId, studentId)));
    }
}
