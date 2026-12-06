package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/**
 * The users and access history the administrator is looking at, to print as
 * a PDF with the cover and the table of the other Backoffice reports. The
 * rows come from users-service through the screen, already worded.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Historial de usuarios y accesos a imprimir en PDF")
public class UsersAuditPdfRequestDto {

    /** Most rows one PDF holds: the export cap of the audit screen. */
    public static final int MAX_ROWS = 1000;

    /** Longest language tag accepted, such as es-AR. */
    private static final int MAX_LANGUAGE = 5;

    /** Longest text of the period and of the filters. */
    private static final int MAX_TEXT = 500;

    /** Language: es, en or pt; a region (es-AR) is ignored. */
    @Size(max = MAX_LANGUAGE)
    @Schema(description = "Idioma del informe", example = "es")
    private String language;

    /** Period the rows cover, already worded by the screen. */
    @Size(max = MAX_TEXT)
    @Schema(description = "Período elegido", example = "Últimos 7 días")
    private String period;

    /** Filters the rows were chosen with, already worded; empty without filters. */
    @Size(max = MAX_TEXT)
    @Schema(description = "Filtros aplicados", example = "Módulo: Cuentas")
    private String filters;

    /** The rows, in the order of the screen. */
    @NotNull
    @Valid
    @Size(max = MAX_ROWS)
    @Schema(description = "Filas del historial, en el orden de la pantalla")
    private List<UsersAuditPdfRowDto> rows;
}
