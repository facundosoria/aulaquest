package com.utn.tpi.roadmap.models;

/**
 * De dónde sale la nota del ranking por notas (T-45.11), según
 * {@code app.ranking.score-source}.
 */
public enum RankingScoreSource {

    /** Promedio de mejores notas, de los eventos de cierre. */
    LOCAL,

    /** Nota final del Motor ({@code final_score}), por HTTP. */
    MOTOR
}
