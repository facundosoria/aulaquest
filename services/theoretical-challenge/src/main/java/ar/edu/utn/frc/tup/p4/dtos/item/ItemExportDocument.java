package ar.edu.utn.frc.tup.p4.dtos.item;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * HU114 - Contrato JSON versionado compartido por la exportacion y la importacion.
 *
 * @param schemaVersion version del formato, independiente de las versiones de preguntas
 * @param items preguntas en orden estable
 */
public record ItemExportDocument(@JsonProperty("schema_version") int schemaVersion, List<ItemExportQuestion> items) {
    /** Version del documento portable que leen y escriben los formatos JSON. */
    public static final int SCHEMA_VERSION = 1;
}
