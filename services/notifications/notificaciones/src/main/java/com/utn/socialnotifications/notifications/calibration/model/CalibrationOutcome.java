package com.utn.socialnotifications.notifications.calibration.model;

import java.util.Optional;

/**
 * Resultados de calibración que se avisan al docente del curso, con el texto en español que ve.
 *
 * <p>Cada constante fija el tipo de evento que consume tpi-notifications desde {@code llm.events}, el
 * título y el cuerpo del aviso. Los textos no mencionan métricas, códigos de falla ni jerga interna: el
 * docente solo necesita saber qué pasó y qué puede hacer.</p>
 */
public enum CalibrationOutcome {

    /** La corrida cumple la tolerancia esperada. */
    APPROVED("CALIBRATION_APPROVED", "Calibración aprobada",
            "El evaluador de IA de tu curso cumplió con la tolerancia esperada. "
                    + "Podés revisar el resultado en la consola de calibración.", false),

    /** La corrida terminó, pero se aparta demasiado de las calificaciones de referencia. */
    OUT_OF_TOLERANCE("CALIBRATION_OUT_OF_TOLERANCE", "Calibración fuera de tolerancia",
            "El evaluador de IA de tu curso se aparta demasiado de tus calificaciones de referencia. "
                    + "Revisá los casos y volvé a calibrar desde la consola de calibración.", false),

    /** La corrida no pudo ejecutarse por un problema técnico. */
    RUN_FAILED("CALIBRATION_RUN_FAILED", "La calibración no pudo completarse",
            "Hubo un problema técnico al calibrar el evaluador de IA de tu curso. "
                    + "Podés volver a lanzarla desde la consola de calibración.", false),

    /** La calibración quedó activa para el curso. Solo interesa la activación de curso, no la de plataforma. */
    ACTIVATED("CALIBRATION_ACTIVATED", "Evaluador de IA activado",
            "La calibración de tu curso quedó activa y el evaluador de IA ya se usa en las evaluaciones.", true),

    /** La activación del curso dejó de ser válida. Solo interesa la de curso, no la de plataforma. */
    SUSPENDED("CALIBRATION_SUSPENDED", "Evaluador de IA suspendido",
            "La calibración de tu curso dejó de ser válida y el evaluador de IA no se usará hasta "
                    + "calibrarlo de nuevo.", true),

    /**
     * Las correcciones recientes del docente se alejan de las notas de la IA. Es un aviso: el evaluador
     * sigue activo. El texto aclara el sesgo de la muestra, porque se corrige sobre todo lo dudoso.
     */
    DRIFT_DETECTED("CALIBRATION_DRIFT_DETECTED", "Conviene recalibrar el evaluador de IA",
            "En tus últimas correcciones, las notas de la IA se alejaron de las tuyas más de lo esperado. "
                    + "El evaluador sigue activo. Tené en cuenta que corregís sobre todo notas dudosas y "
                    + "apelaciones, que son los casos más difíciles, así que el desvío puede parecer mayor "
                    + "que el real. Si te parece que se desvía, volvé a calibrar desde la consola de calibración.",
            false),

    /**
     * Cambió el segundo evaluador o el árbitro de un curso con calibración vigente. La calibración sigue
     * vigente: es un aviso para recalibrar con el equipo nuevo.
     */
    TEAM_CHANGED("CALIBRATION_TEAM_CHANGED", "Cambió el equipo de evaluación: conviene recalibrar",
            "El equipo de evaluadores de IA de tu curso cambió. La calibración vigente sigue activa, pero "
                    + "se hizo con el equipo anterior. Volvé a calibrar desde la consola de calibración "
                    + "para que refleje al equipo nuevo.", false);

    /** Tipo de evento tal como lo publica llm-service. */
    private final String eventType;

    /** Título del aviso. */
    private final String title;

    /** Cuerpo del aviso. */
    private final String body;

    /** Si el evento solo avisa cuando la activación es de curso y no de plataforma. */
    private final boolean courseScopedOnly;

    /**
     * Crea la constante.
     *
     * @param type tipo de evento de llm-service.
     * @param headline título del aviso.
     * @param detail cuerpo del aviso.
     * @param scopedToCourse si solo aplica a activaciones de curso.
     */
    CalibrationOutcome(final String type, final String headline, final String detail,
                       final boolean scopedToCourse) {
        this.eventType = type;
        this.title = headline;
        this.body = detail;
        this.courseScopedOnly = scopedToCourse;
    }

    /**
     * Tipo de evento tal como lo publica llm-service.
     *
     * @return el tipo de evento.
     */
    public String eventType() {
        return eventType;
    }

    /**
     * Título del aviso.
     *
     * @return el título en español.
     */
    public String title() {
        return title;
    }

    /**
     * Cuerpo del aviso.
     *
     * @return el cuerpo en español.
     */
    public String body() {
        return body;
    }

    /**
     * Indica si el evento solo se avisa para activaciones de curso.
     *
     * @return {@code true} si la activación de plataforma debe ignorarse.
     */
    public boolean courseScopedOnly() {
        return courseScopedOnly;
    }

    /**
     * Busca el resultado que corresponde a un tipo de evento.
     *
     * @param eventType tipo de evento recibido.
     * @return el resultado, o vacío si el evento no es de calibración avisable.
     */
    public static Optional<CalibrationOutcome> fromEventType(final String eventType) {
        if (eventType == null) {
            return Optional.empty();
        }
        for (CalibrationOutcome outcome : values()) {
            if (outcome.eventType.equals(eventType)) {
                return Optional.of(outcome);
            }
        }
        return Optional.empty();
    }
}
