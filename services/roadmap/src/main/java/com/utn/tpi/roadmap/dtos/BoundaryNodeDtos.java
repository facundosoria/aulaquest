package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * Contratos REST del inicio y el fin de las unidades (HU-64).
 */
public interface BoundaryNodeDtos {

    /**
     * Resultado de completar el inicio y el fin de las unidades existentes
     * (T-64.3).
     *
     * @param checkedUnits unidades vigentes revisadas
     * @param completedUnits unidades a las que les faltaba alguno
     * @param createdNodes inicios y fines creados
     */
    record BackfillReport(@JsonProperty("checked_units") int checkedUnits,
                          @JsonProperty("completed_units") List<UUID> completedUnits,
                          @JsonProperty("created_nodes") int createdNodes) {

        /**
         * Copia defensiva.
         */
        public BackfillReport {
            completedUnits = List.copyOf(completedUnits);
        }
    }
}
