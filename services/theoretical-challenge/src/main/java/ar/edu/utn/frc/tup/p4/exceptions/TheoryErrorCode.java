package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Los codigos de error estables del servicio, el contrato comun de errores (issue #93).
 *
 * <p>El front elige el texto que ve la persona solo por este codigo, sin mirar que servicio
 * respondio. Por eso un codigo nunca se renombra ni se reutiliza (regla 8 del issue): si deja de
 * usarse, se marca {@link Deprecated}. Tampoco se agregan los que el servicio no emite: los de
 * negocio llevan el prefijo {@code THEORY_} y el resto son los genericos compartidos por los 13
 * servicios.</p>
 *
 * <p>Los codigos punteados que viajan dentro de {@code message} ({@code attempt.wizard.*},
 * {@code content.*}, ...) siguen ahi sin cambios mientras el front migra; este codigo es el nuevo.</p>
 */
public enum TheoryErrorCode {

    /** Body o parametros invalidos; el detalle por campo va en {@code errors}. */
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST),
    /** JSON ilegible, parametro con tipo invalido o cualquier otro rechazo 4xx sin codigo propio. */
    BAD_REQUEST(HttpStatus.BAD_REQUEST),
    /** Sin identidad. */
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED),
    /** Rol, dueno o quien llama no autorizado; {@code params.reason} dice cual. */
    FORBIDDEN(HttpStatus.FORBIDDEN),
    /** Recurso inexistente (o ajeno, que no se distingue a proposito). */
    NOT_FOUND(HttpStatus.NOT_FOUND),
    /** Ruta inexistente. */
    ROUTE_NOT_FOUND(HttpStatus.NOT_FOUND),
    /** Metodo HTTP que la ruta no acepta. */
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED),
    /** El {@code Accept} del pedido no se puede satisfacer. */
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE),
    /** Media type del cuerpo no soportado. */
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE),
    /** Lock optimista o pesimista, o restriccion de la base. */
    CONFLICT(HttpStatus.CONFLICT),
    /** Una dependencia o Spring no respondio a tiempo; {@code params.dependency} dice cual. */
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    /** Excepcion no prevista; el detalle queda solo en el log. */
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR),

    /** HU82: vencio el plazo para asentar o rectificar una correccion manual. */
    THEORY_CORRECTION_DEADLINE_PASSED(HttpStatus.CONFLICT),
    /** HU56 / CI-75: lote de rectificacion demasiado grande; {@code params.max} es el tope configurado. */
    THEORY_CORRECTION_BULK_TOO_LARGE(HttpStatus.BAD_REQUEST),
    /**
     * Re-analisis: la respuesta no admite re-analisis (paso a la IA, la pregunta no tiene {@code ai_correction}, la
     * sugerencia original no esta o no paso por la IA); {@code params.reason} dice cual.
     */
    THEORY_REANALYSIS_NOT_AVAILABLE(HttpStatus.CONFLICT),
    /** Re-analisis: ya hay uno en curso para la respuesta. */
    THEORY_REANALYSIS_IN_PROGRESS(HttpStatus.CONFLICT),
    /** Re-analisis: se llego al tope por respuesta; {@code params.max} es el tope configurado. */
    THEORY_REANALYSIS_LIMIT_REACHED(HttpStatus.CONFLICT),
    /** HU116-HU117: la alerta ya fue descartada o confirmada y no admite esta accion. */
    THEORY_INTEGRITY_FLAG_RESOLVED(HttpStatus.CONFLICT),
    /** HU116: anular el intento con una pregunta abierta todavia sin corregir; corregila antes de anularla. */
    THEORY_INTEGRITY_ANNUL_NEEDS_CORRECTION(HttpStatus.CONFLICT),

    /** Operacion de mago sobre un intento que no lo es. */
    THEORY_ATTEMPT_NOT_WIZARD(HttpStatus.CONFLICT),
    /** Respuesta a una pregunta que no es la actual del mago. */
    THEORY_ATTEMPT_NOT_CURRENT_QUESTION(HttpStatus.CONFLICT),
    /** Respuesta del mago ya bloqueada. */
    THEORY_ATTEMPT_ANSWER_LOCKED(HttpStatus.CONFLICT),
    /** El mago solo admite navegacion secuencial. */
    THEORY_ATTEMPT_SEQUENTIAL_ONLY(HttpStatus.CONFLICT),
    /** Cambia o borra una respuesta ya guardada. */
    THEORY_ATTEMPT_FORWARD_ONLY(HttpStatus.CONFLICT),
    /** HU102: el plazo del intento ({@code closes_at}) ya paso y la operacion no se admite. */
    THEORY_ATTEMPT_DEADLINE_PASSED(HttpStatus.CONFLICT),
    /**
     * Issue #189: el intento no existe en este servicio (o es de otra organizacion, que no se distingue). Es
     * distinto del 404 generico para que el motor separe "este intento no existe aca" de "todavia no hay nota":
     * con este codigo puede cerrar el intento y liberar la vida reservada.
     */
    THEORY_ATTEMPT_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** Escala de nota invalida. */
    THEORY_CONTENT_GRADE_SCALE_INVALID(HttpStatus.UNPROCESSABLE_ENTITY),
    /** Modo de cuestionario invalido. */
    THEORY_CONTENT_QUIZ_MODE_INVALID(HttpStatus.UNPROCESSABLE_ENTITY),
    /** Mago en modo arcade. */
    THEORY_CONTENT_WIZARD_ARCADE_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_ENTITY),
    /** El mago solo admite opcion multiple. */
    THEORY_CONTENT_WIZARD_MULTIPLE_CHOICE_ONLY(HttpStatus.CONFLICT),
    /** Pocas opciones para el mago; {@code params.min}. */
    THEORY_CONTENT_WIZARD_MIN_OPTIONS(HttpStatus.CONFLICT),
    /** El mago requiere una sola correcta. */
    THEORY_CONTENT_WIZARD_SINGLE_CORRECT(HttpStatus.CONFLICT),
    /** Penalidad no permitida en el mago. */
    THEORY_CONTENT_WIZARD_PENALTY_NOT_ALLOWED(HttpStatus.CONFLICT),
    /** Intentos en curso impiden el cambio. */
    THEORY_CONTENT_WIZARD_ATTEMPTS_IN_PROGRESS(HttpStatus.CONFLICT),
    /** Cambiar puntajes con intentos. */
    THEORY_CONTENT_POINTS_HAS_ATTEMPTS(HttpStatus.CONFLICT),
    /** Puntajes que no corresponden a las preguntas. */
    THEORY_CONTENT_POINTS_QUESTIONS_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY),
    /** La suma no da el puntaje total; {@code params.total}. */
    THEORY_CONTENT_POINTS_TOTAL_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY),
    /** Bolsa de preguntas: reglas de sorteo que no se pueden cumplir; {@code message} dice cual. */
    THEORY_CONTENT_DRAW_RULE_INVALID(HttpStatus.UNPROCESSABLE_ENTITY),
    /** HU53: puntajes manuales incompatibles; {@code params.contentItemIds} identifica las preguntas. */
    THEORY_RECALCULATION_MANUAL_REVIEW_REQUIRED(HttpStatus.CONFLICT),
    /** Copia con revision vieja. */
    THEORY_CONTENT_COPY_STALE_REVISION(HttpStatus.CONFLICT),
    /** El desafio destino ya tiene contenido. */
    THEORY_CONTENT_COPY_DESTINATION_TAKEN(HttpStatus.CONFLICT),

    /** Pregunta del cuestionario que rompe una regla; {@code params.index}, {@code itemVersionId}, {@code rule}. */
    THEORY_QUIZ_ITEMS_INVALID(HttpStatus.UNPROCESSABLE_ENTITY),

    /** Id de opcion reutilizado en una edicion. */
    THEORY_ITEM_OPTION_ID_REUSED(HttpStatus.CONFLICT),
    /** Correccion docente en un contenido inmediato. */
    THEORY_ITEM_TEACHER_REVIEW_IN_IMMEDIATE_CONTENT(HttpStatus.CONFLICT),
    /** Tipo de pregunta diferido; {@code params.type}. */
    THEORY_ITEM_TYPE_DEFERRED(HttpStatus.UNPROCESSABLE_ENTITY),
    /** HU110: el profesor ya tiene una categoria con ese nombre, sin distinguir mayusculas. */
    THEORY_ITEM_CATEGORY_NAME_TAKEN(HttpStatus.CONFLICT),
    /**
     * HU110: se pasa el limite de categorias del curso, de subcategorias de una categoria (BAN-07) o de
     * categorias de una pregunta; {@code params.max}.
     */
    THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED(HttpStatus.UNPROCESSABLE_ENTITY),
    /** BAN-07: el padre pedido ya es una subcategoria; hay un solo nivel. */
    THEORY_ITEM_CATEGORY_TOO_DEEP(HttpStatus.UNPROCESSABLE_ENTITY),
    /** HU114: conversion con perdida; {@code params.itemId}, {@code format}, {@code alternative}. */
    THEORY_ITEM_EXPORT_NOT_REPRESENTABLE(HttpStatus.UNPROCESSABLE_ENTITY),
    /**
     * H-63: el historial no guarda puntajes utilizables para restaurar la entrada elegida (falta el snapshot, un item
     * sin {@code item_version_id} o {@code points} validos, o no cubre todas las preguntas de la version).
     */
    THEORY_HISTORY_SNAPSHOT_INVALID(HttpStatus.UNPROCESSABLE_ENTITY),
    /** HU114: demasiadas preguntas; {@code params.max}. */
    THEORY_ITEM_EXPORT_TOO_MANY_ITEMS(HttpStatus.BAD_REQUEST),
    /** HU51 (CI-66): una edicion que recalcula llego sin la confirmacion del profesor. */
    THEORY_ITEM_RECALCULATION_NOT_CONFIRMED(HttpStatus.PRECONDITION_REQUIRED),
    /** HU51 (CI-54): la pregunta esta en un contenido de un curso archivado. */
    THEORY_ITEM_COURSE_ARCHIVED(HttpStatus.CONFLICT),

    /** HU51: el profesor no es docente con escritura de la cohorte que manda al componer. */
    THEORY_CONTENT_COURSE_COHORT_NOT_MEMBER(HttpStatus.FORBIDDEN),
    /** HU51: la recomposicion trae una cohorte distinta de la del contenido que reemplaza. */
    THEORY_CONTENT_COURSE_COHORT_MISMATCH(HttpStatus.CONFLICT),

    /** Alumnos que no cumplen la retencion; {@code params.blocked}, {@code openAttempts}. */
    THEORY_ANONYMIZATION_RETENTION_NOT_MET(HttpStatus.CONFLICT),
    /** Actividad durante la anonimizacion; {@code params.blocked}. */
    THEORY_ANONYMIZATION_ACTIVITY_DURING_RUN(HttpStatus.CONFLICT),
    /** Lote de anonimizacion demasiado grande; {@code params.max}. */
    THEORY_ANONYMIZATION_BATCH_TOO_LARGE(HttpStatus.BAD_REQUEST),

    /** HU122: la pregunta todavia no tiene nota, o la entrega no esta calificada. */
    THEORY_APPEAL_NOT_GRADED(HttpStatus.CONFLICT),
    /** HU122: pasaron los dias para apelar; {@code params.deadline}. */
    THEORY_APPEAL_DEADLINE_PASSED(HttpStatus.UNPROCESSABLE_ENTITY),
    /** HU122: la pregunta ya tiene una apelacion. */
    THEORY_APPEAL_ALREADY_EXISTS(HttpStatus.CONFLICT),
    /** HU122: la apelacion ya fue resuelta. */
    THEORY_APPEAL_ALREADY_RESOLVED(HttpStatus.CONFLICT),

    /** Etapa 1 de la audiencia: el desafio no tiene curso, y sin cohorte no hay grupos ni alumnos a los que restringir. */
    THEORY_AUDIENCE_NO_COHORT(HttpStatus.CONFLICT),
    /** Etapa 1 de la audiencia: un grupo pedido no es de la cohorte del desafio. */
    THEORY_AUDIENCE_GROUP_NOT_IN_COHORT(HttpStatus.UNPROCESSABLE_ENTITY),
    /** Etapa 1 de la audiencia: un alumno pedido no esta inscripto como alumno en la cohorte del desafio. */
    THEORY_AUDIENCE_STUDENT_NOT_IN_COHORT(HttpStatus.UNPROCESSABLE_ENTITY),
    /**
     * Etapa 1 de la audiencia: se pidio una audiencia restringida sin ningun grupo ni alumno. Para restringir hay que
     * elegir al menos uno; para dejar el desafio para todos se pide la audiencia ALL.
     */
    THEORY_AUDIENCE_EMPTY_RESTRICTION(HttpStatus.UNPROCESSABLE_ENTITY),
    /**
     * Etapa 1 de la audiencia: el alumno no esta en la audiencia del desafio (ni como alumno ni en un grupo). Lo emite
     * el arranque del intento; el front muestra "no disponible para vos". Nombre fijado con el front, sin prefijo THEORY_.
     */
    CHALLENGE_NOT_AVAILABLE_FOR_STUDENT(HttpStatus.FORBIDDEN),

    /** Issue #180: the Idempotency-Key was already used on the same endpoint with a different request. */
    THEORY_IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT);

    /** El status HTTP con el que sale este codigo. */
    private final HttpStatus httpStatus;

    TheoryErrorCode(final HttpStatus status) {
        this.httpStatus = status;
    }

    /**
     * El status HTTP de este codigo.
     *
     * @return el status
     */
    public HttpStatus status() {
        return httpStatus;
    }

    /**
     * El codigo generico que corresponde a un status cuando el rechazo no trae uno propio.
     *
     * @param httpStatus el status de la respuesta
     * @return el generico compartido para ese status
     */
    public static TheoryErrorCode genericFor(final HttpStatus httpStatus) {
        return switch (httpStatus) {
            case UNAUTHORIZED -> UNAUTHENTICATED;
            case FORBIDDEN -> FORBIDDEN;
            case NOT_FOUND -> NOT_FOUND;
            case METHOD_NOT_ALLOWED -> METHOD_NOT_ALLOWED;
            case NOT_ACCEPTABLE -> NOT_ACCEPTABLE;
            case CONFLICT -> CONFLICT;
            case UNSUPPORTED_MEDIA_TYPE -> UNSUPPORTED_MEDIA_TYPE;
            case SERVICE_UNAVAILABLE -> SERVICE_UNAVAILABLE;
            default -> httpStatus.is5xxServerError() ? INTERNAL_ERROR : BAD_REQUEST;
        };
    }
}
