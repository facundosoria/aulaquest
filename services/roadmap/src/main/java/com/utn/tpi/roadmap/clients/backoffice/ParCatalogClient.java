package com.utn.tpi.roadmap.clients.backoffice;

/**
 * Parámetros PAR de Backoffice (contrato T12), leídos por organización.
 * Los valores se piden por REST con la organización del contexto y se cachean;
 * los cambios llegan por evento.
 * Nada se hardcodea: el dueño de cada valor es Backoffice.
 */
public interface ParCatalogClient {

    /**
     * XP base por dificultad (PAR-01).
     * @return valores vigentes de easy, medium y hard
     * @throws ParUnavailableException si Backoffice no responde o el valor es inválido
     */
    ParBaseXp baseXp();

    /**
     * XP por todas las claves de PAR-01, incluidas las dificultades custom.
     * @return mapa de clave a XP vigente
     * @throws ParUnavailableException si Backoffice no responde o el valor es inválido
     */
    java.util.Map<String, Integer> difficultyXp();

    /**
     * Curva de niveles (PAR-09): umbrales en orden.
     * @return niveles con su XP requerido, en orden de curva
     * @throws ParUnavailableException si Backoffice no responde o el valor es inválido
     */
    java.util.List<ParLevel> levelCurve();

    /**
     * Vidas iniciales y techo (PAR-12).
     * @return valores vigentes de initialLives y maxLives
     * @throws ParUnavailableException si Backoffice no responde o el valor es inválido
     */
    ParLives lives();

    /**
     * Olvida el valor cacheado para que el próximo uso lo vuelva a pedir.
     * Lo llama el evento {@code GLOBAL_CONFIGURATION_CHANGED}.
     * @param organizationId organización del evento; null si es de plataforma,
     *                       que invalida la clave en todas las organizaciones
     * @param paramKey clave cambiada
     */
    void invalidate(java.util.UUID organizationId, String paramKey);
}
