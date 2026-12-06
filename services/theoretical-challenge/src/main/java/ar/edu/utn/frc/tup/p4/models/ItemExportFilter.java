package ar.edu.utn.frc.tup.p4.models;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * HU114 - Filtros combinables de exportacion, con los nombres de query del banco HU110/HU111.
 *
 * @param categoryId categoria privada del docente; ADMIN puede filtrar cualquier categoria activa
 * @param cohortId curso; un docente autorizado puede exportar su banco compartido
 * @param type tipo de la version vigente
 */
public record ItemExportFilter(@Schema(description = "Categoria activa del banco") Long categoryId,
                               @Schema(description = "Curso/cohorte autorizado por CourseBankGuard") UUID cohortId,
                               @Schema(description = "Tipo de la version vigente") ItemType type) {
}
