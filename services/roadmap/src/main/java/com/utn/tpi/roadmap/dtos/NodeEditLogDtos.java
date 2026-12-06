package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Log de edición de un nodo (HU-41, CA6, T-41.4).
 */
public interface NodeEditLogDtos {

    /**
     * Una edición con autor, fecha, campos y afectados.
     * @param nodeId nodo editado
     * @param editedBy profesor que editó, o null sin autor
     * @param editedAt momento de la edición
     * @param changedFields nombres de los campos cambiados
     * @param affectedStudents alumnos con progreso al leer el log
     */
    record EditLogEntry(@JsonProperty("node_id") UUID nodeId,
                        @JsonProperty("edited_by") UUID editedBy,
                        @JsonProperty("edited_at") Instant editedAt,
                        @JsonProperty("changed_fields") List<String> changedFields,
                        @JsonProperty("affected_students") long affectedStudents) {
    }
}
