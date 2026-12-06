package com.utn.tpi.roadmap.models;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Estado de frescura de los datos incluidos en la vista del ranking (T-45.7).
 */
@Schema(description = "Estado de frescura de los datos del ranking: FRESH, DEGRADED o STALE")
public enum RankingDataStatus {

    /** Ranking completo con datos remotos disponibles. */
    FRESH,

    /** Faltó Accounting, Backoffice o algún perfil de Users. */
    DEGRADED,

    /** Ranking recuperado de la caché en memoria por fallo en la base. */
    STALE
}
