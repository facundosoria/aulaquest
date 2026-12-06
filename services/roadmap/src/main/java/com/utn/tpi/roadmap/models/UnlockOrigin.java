package com.utn.tpi.roadmap.models;

/**
 * Por qué se registró un desbloqueo en {@code node_unlock} (T-03.3).
 */
public enum UnlockOrigin {

    /** El alumno lo alcanzó al superar un prerrequisito. Trae nodo y evento causantes. */
    PROGRESS,

    /** El alumno alcanzó el XP mínimo de la regla (T-20.2). Sin nodo causante. */
    XP
}
