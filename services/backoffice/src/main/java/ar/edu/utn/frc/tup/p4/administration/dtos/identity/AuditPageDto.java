package ar.edu.utn.frc.tup.p4.administration.dtos.identity;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Pagina de auditoria devuelta por el Tema 01.
 * Corresponde a la forma {items, total, nextOffset} acordada en el
 * contrato de lectura de auditoria con T01.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AuditPageDto {

    /** Registros de auditoria de la pagina solicitada. */
    private List<AuditEntryDto> items;

    /** Cantidad total de registros que cumplen el filtro. */
    private Long total;

    // This page is also our own HTTP answer, so it is written in snake_case;
    // the camelCase alias keeps reading T01 until users-service ships its
    // snake_case wire.
    /** Offset de la pagina siguiente, null si no hay mas. */
    @JsonProperty("next_offset")
    @JsonAlias("nextOffset")
    private Integer nextOffset;

    /** Whether database sorting was applied; always true. */
    @JsonProperty("sort_applied")
    @Schema(description = "Always true: sorting applies to the full database result "
            + "before pagination, with no actor-name row cap")
    @Builder.Default
    private boolean sortApplied = true;
}
