package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportCheckResponse;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportDocument;
import ar.edu.utn.frc.tup.p4.models.ItemExportFilter;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.PermissionCheck;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.ItemExportService;
import ar.edu.utn.frc.tup.p4.services.ItemExportService.ExportFile;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HU114 - Descarga privada del banco para personas con rol PROFESSOR o ADMIN. */
@CoursesUnavailableResponse
@RestController
@RequestMapping("${app.endpoints.items}")
@RequiredArgsConstructor
public class ItemExportController {
    /** Tipo OpenAPI del archivo binario y de la cabecera de descarga. */
    private static final String STRING_SCHEMA = "string";
    /** Formato OpenAPI de las descargas binarias. */
    private static final String BINARY_SCHEMA = "binary";
    /** Seleccion y serializacion de las preguntas autorizadas. */
    private final ItemExportService exports;

    /** HU112 - Another organization's evaluation answers the same 404 as a missing one. */
    private final OrganizationGuard organizations;

    /** Checks organization-wide item audit access through authz-starter. */
    private final PermissionCheck permissionCheck;

    /**
     * Descarga las preguntas que el formato puede escribir; las demas quedan afuera (ver {@link #check}).
     * @param format csv, xlsx, json, gift o xml, obligatorio y en minusculas
     * @param filter filtros combinables con los nombres del banco
     * @param principal persona autenticada por el gateway
     * @return archivo adjunto, sin cache por contener claves de correccion
     */
    @Operation(summary = "Exportar preguntas del banco (HU114)",
            description = "Formatos csv, xlsx, json, gift y xml. Maximo 200 preguntas, sin truncar. "
                    + "Sin cohortId: propias; con cohortId autorizado: banco del curso. ADMIN puede exportar cualquier banco. "
                    + "CSV/XLSX usan las columnas de la plantilla de importacion. CSV, XLSX y Moodle XML escriben "
                    + "MULTIPLE_CHOICE de una correcta, TRUE_FALSE, SHORT_ANSWER, NUMERIC, OPEN_ANSWER, MATCHING y "
                    + "ORDERING; GIFT, los mismos menos ORDERING (GET /items/imports/formats). Fuera de JSON sale solo la "
                    + "primera categoria. Una pregunta que el formato no puede escribir sin perder datos queda afuera "
                    + "del archivo y las demas se exportan; GET /items/export/check dice antes cuales y por que. JSON "
                    + "conserva todos los tipos, criterios y categorias. CSV/XLSX llevan la rubrica de texto de una "
                    + "abierta en la columna rubric y Moodle XML en graderinfo; GIFT no puede. "
                    + "BAN-02: en CSV, un texto que empieza con =, +, - o @ sale con un apostrofo adelante para que la "
                    + "planilla no lo tome como formula; la importacion CSV lo quita. BAN-04: ai_correction viaja en "
                    + "JSON y en la columna ai_correction de CSV/XLSX; GIFT y Moodle XML exportan la pregunta sin esa "
                    + "marca.")
    @ApiResponse(responseCode = "200", description = "Archivo bank_items_export_[timestamp].[ext]",
            headers = @Header(name = "Content-Disposition", description = "attachment; filename=bank_items_export_[timestamp].[ext]",
                    schema = @Schema(type = STRING_SCHEMA)),
            content = {@Content(mediaType = "text/csv", schema = @Schema(type = STRING_SCHEMA, format = BINARY_SCHEMA)),
                    @Content(mediaType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            schema = @Schema(type = STRING_SCHEMA, format = BINARY_SCHEMA)),
                    @Content(mediaType = "application/json", schema = @Schema(implementation = ItemExportDocument.class)),
                    @Content(mediaType = "text/plain", schema = @Schema(type = STRING_SCHEMA, format = BINARY_SCHEMA)),
                    @Content(mediaType = "application/xml", schema = @Schema(type = STRING_SCHEMA, format = BINARY_SCHEMA))})
    @ApiResponse(responseCode = "400", description = "Formato/filtros invalidos; "
            + "THEORY_ITEM_EXPORT_TOO_MANY_ITEMS con params.max si excede el limite",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "401", description = "No autenticado",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "403", description = "Rol o pertenencia al curso insuficiente",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "404", description = "Categoria inexistente, ajena o dada de baja",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "503", description = "Cursos no disponible al verificar la pertenencia",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @GetMapping("/export")
    @PreAuthorize(Permissions.PERSON)
    // HU112 D-P7: an export is a download, so it never runs on a stale permission during the cache grace.
    @RequirePermission(value = Permissions.ITEM_EXPORT, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN},
            sensitive = true)
    public ResponseEntity<byte[]> export(
            @Parameter(schema = @Schema(allowableValues = {"csv", "xlsx", "json", "gift", "xml"})) @RequestParam final String format,
                                         @ParameterObject final ItemExportFilter filter,
                                         @AuthenticationPrincipal final GatewayPrincipal principal) {
        final boolean organizationAuditor = permissionCheck.holds(Permissions.ITEM_AUDIT, Permissions.ADMIN);
        final ExportFile file = exports.export(organizations.callerOrganization(principal), format, filter,
                principal.id(), organizationAuditor);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .cacheControl(CacheControl.noStore()).body(file.content());
    }

    /**
     * Antes de descargar: cuantas preguntas entran en el formato y cuales quedan afuera, con su motivo.
     * @param format csv, xlsx, json, gift o xml, obligatorio y en minusculas
     * @param filter los mismos filtros de la descarga
     * @param principal persona autenticada por el gateway
     * @return las que entran y las que no
     */
    @Operation(summary = "Verificar una exportacion antes de descargarla (HU114)",
            description = "Con los mismos parametros de GET /items/export, dice cuantas preguntas se exportan y cuales "
                    + "quedan afuera porque el formato no puede escribirlas sin perder datos, con su enunciado y el "
                    + "motivo. No arma el archivo. Mismos permisos y limite de 200 preguntas que la descarga.")
    @ApiResponse(responseCode = "200", description = "Las preguntas que entran y las que no",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ItemExportCheckResponse.class)))
    @ApiResponse(responseCode = "400", description = "Formato/filtros invalidos; "
            + "THEORY_ITEM_EXPORT_TOO_MANY_ITEMS con params.max si excede el limite",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "401", description = "No autenticado",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "403", description = "Rol o pertenencia al curso insuficiente",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "404", description = "Categoria inexistente, ajena o dada de baja",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "503", description = "Cursos no disponible al verificar la pertenencia",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @GetMapping(value = "/export/check", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(Permissions.PERSON)
    // Reads the same statements as the download, so it asks for the same fresh permission.
    @RequirePermission(value = Permissions.ITEM_EXPORT, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN},
            sensitive = true)
    public ResponseEntity<ItemExportCheckResponse> check(
            @Parameter(schema = @Schema(allowableValues = {"csv", "xlsx", "json", "gift", "xml"})) @RequestParam final String format,
            @ParameterObject final ItemExportFilter filter,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final boolean organizationAuditor = permissionCheck.holds(Permissions.ITEM_AUDIT, Permissions.ADMIN);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(exports.check(
                organizations.callerOrganization(principal), format, filter, principal.id(), organizationAuditor));
    }
}
