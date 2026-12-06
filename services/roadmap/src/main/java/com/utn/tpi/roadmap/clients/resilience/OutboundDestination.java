package com.utn.tpi.roadmap.clients.resilience;

/**
 * Servicio de destino de una llamada saliente. Se declara en cada cliente porque
 * todos usan la URL del Gateway: por host, una caída de Courses cortaría también
 * las llamadas a Accounting.
 */
public enum OutboundDestination {

    /** Emisión del token técnico. */
    AUTH("auth"),

    /** Courses. */
    COURSES("courses"),

    /** Accounting. */
    ACCOUNTING("accounting"),

    /** Backoffice. */
    BACKOFFICE("backoffice"),

    /** Motor de desafíos. */
    MOTOR("motor"),

    /** Notas de una cohorte en el Motor, con breaker propio. */
    MOTOR_GRADES("motor-grades"),

    /** Próximo intento con una vida en juego, desde el gate (#438). */
    MOTOR_ATTEMPT_STAKES("motor-attempt-stakes"),

    /** La misma consulta por lote, desde el mapa, con otro breaker (#438). */
    MOTOR_ATTEMPT_STAKES_BATCH("motor-attempt-stakes-batch"),

    /** Usuarios. */
    USERS("users"),

    /** Market. */
    MARKET("market");

    /** Nombre del breaker y de su etiqueta en las métricas. */
    private final String label;

    OutboundDestination(String name) {
        this.label = name;
    }

    /**
     * Nombre estable del breaker de este destino.
     * @return nombre del breaker
     */
    public String breakerName() {
        return label;
    }
}
