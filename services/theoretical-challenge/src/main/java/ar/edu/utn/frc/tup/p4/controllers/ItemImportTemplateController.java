package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.ItemImportTemplateService;
import ar.edu.utn.frc.tup.p4.services.ItemImportTemplateService.TemplateFile;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HU108 - Descargar la plantilla de la importacion de preguntas, en cualquier formato que se importa (#8206, CA1).
 *
 * <p>Va aparte de {@link ItemFileImportController}, que produce JSON: aca la respuesta es un archivo, y los errores
 * siguen saliendo como {@code ErrorApi}, igual que en la exportacion de HU114.</p>
 */
@RestController
@RequestMapping("${app.endpoints.items}")
@RequiredArgsConstructor
public class ItemImportTemplateController {

    /** Tipo OpenAPI del archivo binario y de la cabecera de descarga. */
    private static final String STRING_SCHEMA = "string";

    /** Formato OpenAPI de los bytes del archivo. */
    private static final String BINARY = "binary";

    /** El formato si no se pide otro: el CSV se abre en cualquier planilla. */
    private static final String DEFAULT_FORMAT = "csv";

    /** La plantilla en cada formato. */
    private final ItemImportTemplateService templates;

    /**
     * Descarga la plantilla con un ejemplo de cada tipo admitido.
     *
     * @param format {@code csv} (por defecto), {@code xlsx}, {@code json}, {@code xml} o {@code gift}, en minuscula
     * @return la plantilla como archivo adjunto
     */
    @Operation(summary = "Descargar la plantilla de importacion de preguntas (HU108)",
            description = "Devuelve la plantilla con las columnas que lee POST /items/imports y un ejemplo de cada tipo "
                    + "admitido (MULTIPLE_CHOICE, TRUE_FALSE, SHORT_ANSWER, NUMERIC, OPEN_ANSWER, MATCHING y ORDERING). "
                    + "El CSV va en UTF-8 con BOM y separado por comas; el XLSX trae cada valor en su tipo de celda, el "
                    + "encabezado fijo y una lista con los tipos. JSON, Moodle XML y GIFT llevan las mismas preguntas "
                    + "escritas como las exporta el banco; GIFT sin ORDERING, que no puede escribir. Todas se importan "
                    + "sin cambios. PROFESSOR o GESTOR con item.write; "
                    + "la importacion valida ademas su pertenencia y escritura en el curso de destino.")
    @ApiResponse(responseCode = "200", description = "La plantilla, plantilla-importacion-preguntas.<format>",
            headers = @Header(name = "Content-Disposition",
                    description = "attachment; filename=plantilla-importacion-preguntas.[csv|xlsx|json|xml|gift]",
                    schema = @Schema(type = STRING_SCHEMA)),
            content = {@Content(mediaType = "text/csv", schema = @Schema(type = STRING_SCHEMA, format = BINARY)),
                    @Content(mediaType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            schema = @Schema(type = STRING_SCHEMA, format = BINARY)),
                    @Content(mediaType = "application/json", schema = @Schema(type = STRING_SCHEMA, format = BINARY)),
                    @Content(mediaType = "application/xml", schema = @Schema(type = STRING_SCHEMA, format = BINARY)),
                    @Content(mediaType = "text/plain", schema = @Schema(type = STRING_SCHEMA, format = BINARY))})
    @ApiResponse(responseCode = "400", description = "Un formato que no se ofrece "
            + "('format: item_import.format.unsupported; allowed: csv, gift, json, xlsx, xml')",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "401", description = "Sin identidad del gateway",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "403", description = "Sin permiso de escritura del banco de preguntas",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @GetMapping("/imports/template")
    @PreAuthorize(Permissions.PERSON)
    // HU112: the template is the first step of an import, so it asks for the import's permission.
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<byte[]> template(
            @Parameter(description = "Formato de la plantilla", schema = @Schema(allowableValues = {"csv", "xlsx", "json", "xml", "gift"},
                    defaultValue = DEFAULT_FORMAT))
            @RequestParam(defaultValue = DEFAULT_FORMAT) final String format) {
        final TemplateFile file = templates.template(format);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .body(file.content());
    }
}
