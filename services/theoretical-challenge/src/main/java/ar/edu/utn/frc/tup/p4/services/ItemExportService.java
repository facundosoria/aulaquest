package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportCheckResponse;
import ar.edu.utn.frc.tup.p4.models.ItemExportFilter;

import java.util.UUID;

/** HU114 - Seleccion autorizada del banco y construccion de la descarga. */
public interface ItemExportService {
    /** Maximo de preguntas de una descarga directa, sin truncar resultados. */
    int MAX_QUESTIONS = 200;

    /**
     * Exporta las versiones vigentes de preguntas activas originales del banco (CI-72).
     * @param organizationId HU112: the caller's organization; only its questions are exported
     * @param format formato obligatorio
     * @param filter filtros opcionales
     * @param userId usuario autenticado por el gateway
     * @param organizationAuditor whether the caller has the organization audit permission
     * @return archivo y sus cabeceras
     */
    ExportFile export(UUID organizationId, String format, ItemExportFilter filter, String userId,
                      boolean organizationAuditor);

    /**
     * Lo que exportaria {@link #export} con los mismos datos, sin armar el archivo: cuantas preguntas entran en el
     * formato y cuales quedan afuera, con su motivo. Sirve para avisarle al profesor antes de descargar.
     * @param organizationId HU112: the caller's organization
     * @param format formato obligatorio
     * @param filter filtros opcionales
     * @param userId usuario autenticado por el gateway
     * @param organizationAuditor whether the caller has the organization audit permission
     * @return las que entran y las que no
     */
    ItemExportCheckResponse check(UUID organizationId, String format, ItemExportFilter filter, String userId,
                                  boolean organizationAuditor);

    /**
     * Una descarga ya generada, nunca una entidad JPA serializada.
     * @param fileName nombre canonico con timestamp UTC (CI-76)
     * @param contentType tipo MIME
     * @param content bytes del archivo
     */
    record ExportFile(String fileName, String contentType, byte[] content) {
        /**
         * Conserva una copia de los bytes para que el resultado no cambie desde afuera.
         */
        public ExportFile {
            content = content.clone();
        }

        /** @return copia de los bytes */
        @Override
        public byte[] content() {
            return content.clone();
        }
    }
}
