package com.utn.tpi.roadmap.models;

/**
 * Cómo trata un desafío las vidas del alumno al iniciarlo (HU-15, T-15.4).
 * Es dato propio de Roadmap: el Motor recibe el tipo de intento derivado
 * ({@code NORMAL}, {@code LIVES} o {@code LLM}).
 */
public enum LivesPolicy {

    /** Desafío común: sin vidas libres no se inicia (valor por defecto). */
    STANDARD,

    /** Recuperación de vida: solo con 0 vidas actuales (#443). */
    RECOVERY,

    /**
     * Perfil de vidas que no consume una vida al iniciarse. El nombre histórico
     * se conserva a propósito: identifica el perfil de vidas, no una IA (la IA
     * del intento viaja aparte, como {@code llm_allowed}).
     */
    LLM;

    /**
     * Indica si el desafío se puede iniciar sin vidas libres.
     * @return true para recuperación y para los intentos que no consumen vidas
     */
    public boolean exemptFromLivesCheck() {
        return this != STANDARD;
    }

    /**
     * Indica si el desafío exige cero vidas actuales al abrir.
     * @return true solo para recuperación
     */
    public boolean offeredOnlyWithoutLives() {
        return this == RECOVERY;
    }
}
