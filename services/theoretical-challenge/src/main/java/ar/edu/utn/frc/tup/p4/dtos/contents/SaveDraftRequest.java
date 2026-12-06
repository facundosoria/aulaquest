package ar.edu.utn.frc.tup.p4.dtos.contents;

import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * HU47: reemplazo completo de respuestas parciales; lista vacia permite limpiarlas.
 * @param answers respuestas con la estampa item_version_id de HU15 (CI-53)
 */
public record SaveDraftRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<StudentContentResponse.Answer> answers) {
}
