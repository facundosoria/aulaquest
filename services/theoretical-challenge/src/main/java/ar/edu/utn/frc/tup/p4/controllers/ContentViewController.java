package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.contents.EditableContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.TeacherContentResponse;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.services.ContentEditReader;
import ar.edu.utn.frc.tup.p4.services.ContentReader;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** HU15: rutas configurables y autorizacion separada para cada proyeccion. */
@CoursesUnavailableResponse
@RestController
@RequestMapping(value = "${app.paths.contents}", produces = "application/json")
@ApiResponses({
        @ApiResponse(responseCode = "401", description = "Falta la identidad del gateway",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "403", description = "Rol, pertenencia o vale no autorizado",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "404", description = "Contenido inexistente",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "409", description = "Entrega cerrada sin presentacion o composicion inconsistente",
                content = @Content(schema = @Schema(implementation = ErrorApi.class)))
})
public class ContentViewController {

    /** Construye las proyecciones sin exponer entidades. */
    private final ContentReader reader;

    /** HU112: the content must be of the caller's organization. */
    private final OrganizationGuard organizations;

    /** Lee el cuestionario vigente de un desafio para editarlo. */
    private final ContentEditReader editReader;

    /**
     * Recibe los servicios de lectura.
     * @param contentReader servicio de proyecciones
     * @param guard         HU112: the organization check of the content
     * @param contentEditReader lectura del cuestionario de un desafio para editarlo
     */
    public ContentViewController(final ContentReader contentReader, final OrganizationGuard guard,
                                 final ContentEditReader contentEditReader) {
        this.reader = contentReader;
        this.organizations = guard;
        this.editReader = contentEditReader;
    }

    /**
     * Solo el profesor dueno puede ver las claves de correccion.
     * @param teacher identidad del profesor
     * @param contentId contenido solicitado
     * @return preguntas con criterio, sin borradores de alumnos
     */
    @Operation(summary = "Leer el contenido propio con sus claves de correccion")
    @ApiResponse(responseCode = "200", description = "Preguntas del profesor con sus claves",
            content = @Content(schema = @Schema(implementation = TeacherContentResponse.class)))
    @GetMapping("/{contentId}/teacher-view")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<TeacherContentResponse> teacher(
            @AuthenticationPrincipal final GatewayPrincipal teacher, @PathVariable final UUID contentId) {
        organizations.requireContent(teacher, contentId);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(reader.teacher(teacher.id(), contentId));
    }

    /**
     * El cuestionario vigente de un desafio propio, para volver a abrirlo en el compositor.
     * @param teacher identidad del profesor
     * @param challengeId el desafio del motor
     * @return la vista del profesor y cuantos intentos tiene
     */
    @Operation(summary = "Leer el cuestionario vigente de un desafio para editarlo",
            description = "Devuelve el contenido mas nuevo del desafio con sus claves de correccion, y cuantos "
                    + "intentos abiertos y entregas tiene: si se edita, siguen con su version. 404 si el desafio no "
                    + "tiene cuestionario; 403 si es de otro profesor.")
    @ApiResponse(responseCode = "200", description = "El cuestionario y sus intentos",
            content = @Content(schema = @Schema(implementation = EditableContentResponse.class)))
    @ApiResponse(responseCode = "404", description = "El desafio no tiene cuestionario",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @GetMapping("/by-challenge/{challengeId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<EditableContentResponse> forChallenge(
            @AuthenticationPrincipal final GatewayPrincipal teacher, @PathVariable final UUID challengeId) {
        organizations.requireAssertedChallenge(organizations.callerOrganization(teacher), challengeId);
        final EditableContentResponse editable = editReader.forChallenge(teacher.id(), challengeId);
        organizations.requireContent(teacher, editable.content().contentId());
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(editable);
    }
}
