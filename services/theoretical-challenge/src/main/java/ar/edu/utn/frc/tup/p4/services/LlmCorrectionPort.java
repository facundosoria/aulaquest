package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse;
import ar.edu.utn.frc.tup.p4.models.AiUnavailableReason;

import java.util.Locale;
import java.util.UUID;

/**
 * HU91 (#8455): el puerto hacia el Tema 07 ({@code llm-service}) para la sugerencia de correccion de una
 * respuesta abierta. La correccion no se reimplementa aca (regla 6 del contrato): se pide.
 *
 * <p>Nunca lanza por una falla del Tema 07: la devuelve como {@link Unavailable}, y quien llama deja la
 * respuesta en la cola manual sin sugerencia (HU91-CA3). Asi una falla nunca termina en una nota
 * inventada.</p>
 */
public interface LlmCorrectionPort {

    /** Contador de los pedidos de sugerencia; en Prometheus, {@code teoricos_llm_suggestions_total}. */
    String REQUESTS_METRIC = "teoricos.llm.suggestions";

    /** Etiqueta del contador con el resultado del pedido. */
    String OUTCOME_TAG = "outcome";

    /**
     * Pide la sugerencia de una respuesta abierta.
     *
     * @param organizationId HU112: organization of the persisted content; the gateway removes
     *                       {@code X-Organization-Id} for service tokens, so send {@code ?organization_id=}
     * @param courseCohortId la cohorte del pedido de generacion (D1 de HU91), que va en la ruta
     * @param request        el enunciado, la respuesta, la respuesta modelo y el origen; sin datos del alumno
     * @param idempotencyKey la clave derivada de la respuesta a corregir: un reintento usa la misma (HU91-CA6)
     * @return la sugerencia, que el pedido sigue en curso, o por que no hay sugerencia
     */
    Outcome suggest(UUID organizationId, UUID courseCohortId, OpenAnswerCorrectionRequest request, UUID idempotencyKey);

    /** Lo que resulto de pedir la sugerencia. */
    sealed interface Outcome permits Suggested, InProgress, AiUnavailable, Unavailable {
    }

    /**
     * El Tema 07 respondio la sugerencia.
     *
     * @param correction lo que respondio, ya validado
     */
    record Suggested(OpenAnswerCorrectionResponse correction) implements Outcome {
    }

    /**
     * La IA fallo, trae el resultado sin IA: {@code 200} con {@code ai_outcome: UNAVAILABLE} y el veredicto de
     * terminos clave ({@code correct} y {@code review_reason}). No es una sugerencia todavia: se guarda como
     * respaldo y la IA se sigue reintentando hasta {@code give-up-after}; si responde, gana la de la IA.
     *
     * @param correction lo que respondio, con el resultado sin IA
     */
    record AiUnavailable(OpenAnswerCorrectionResponse correction) implements Outcome {

        /**
         * Avisos de IA - Por que la IA no corrigio, para el profesor: el motivo de politica del Tema 07, o
         * {@link AiUnavailableReason#TECHNICAL} si no lo trae o es desconocido.
         *
         * @return el motivo
         */
        public AiUnavailableReason reason() {
            return AiUnavailableReason.ofPolicy(correction.unavailableReason());
        }
    }

    /** {@code 409 request_in_progress}: el primer pedido con esa clave sigue en curso; se reintenta despues. */
    record InProgress() implements Outcome {
    }

    /**
     * No hay sugerencia: la respuesta queda en la cola manual (HU91-CA3).
     *
     * @param failure      por que
     * @param policyReason el {@code unavailable_reason} del Tema 07 con {@link Failure#AI_UNAVAILABLE}, o {@code null}
     */
    record Unavailable(Failure failure, String policyReason) implements Outcome {

        /**
         * Una falla sin motivo de politica del Tema 07.
         *
         * @param why por que
         */
        public Unavailable(final Failure why) {
            this(why, null);
        }

        /**
         * Avisos de IA - Por que no hay correccion de la IA, para el profesor. Nunca el detalle tecnico (D20).
         *
         * @return el motivo
         */
        public AiUnavailableReason reason() {
            return switch (failure) {
                case BLANK_ANSWER -> AiUnavailableReason.BLANK_ANSWER;
                case DISABLED -> AiUnavailableReason.AI_DISABLED;
                case AI_UNAVAILABLE -> AiUnavailableReason.ofPolicy(policyReason);
                default -> AiUnavailableReason.TECHNICAL;
            };
        }
    }

    /**
     * Por que no hubo sugerencia. Es la etiqueta {@code outcome} de la metrica de los pedidos.
     *
     * <p>Cada falla dice ademas si es {@link #retryable() pasajera}: la catedra fijo que una falla tecnica
     * nunca cuenta como nota, se reintenta o queda pendiente. Las pasajeras se reintentan como el {@code 409}
     * (siguen {@code REQUESTED} hasta {@code give-up-after}); las demas son errores que no cambian al
     * reintentar y dejan la respuesta sin sugerencia al primer intento (HU91-CA3).</p>
     */
    enum Failure {
        /**
         * {@code 404}: the operation may be disabled, or course ownership may be unresolved or rejected when
         * organization enforcement is on. A temporary Courses lookup failure can also produce this response. The
         * current worker does not retry this failure category automatically.
         */
        DISABLED(false),
        /** {@code 401} o {@code 403}: el scope o el alta del cliente. Sin renovar el token ni reintentar: es config. */
        REJECTED(false),
        /** Cualquier otro {@code 4xx}, como un {@code 400} o el {@code 422 idempotency_key_reused}. Pedido invalido: no reintentable. */
        CLIENT_ERROR(false),
        /** COR-07: cuota temporal del corrector o gateway; reintentar en otro barrido con la misma clave. */
        RATE_LIMITED(true),
        /** Un {@code 5xx}, incluido el {@code 503} del gateway. Pasajera: el Tema 07 puede responder bien mas tarde. */
        SERVER_ERROR(true),
        /** No se pudo conectar o no respondio a tiempo. Pasajera: un corte o una demora momentanea. */
        TRANSPORT(true),
        /** Respondio {@code 200} con algo que no se puede usar. No reintentable: con la misma clave daria lo mismo. */
        INVALID_RESPONSE(false),
        /**
         * No se pudo obtener el token de servicio: el Tema 07 ni se llamo. Pasajera (D17): la causa dominante es
         * transitoria -el endpoint del token caido, un {@code 429}, o el secreto todavia sin inyectar por Vault al
         * arranque-; una mala configuracion real aparece como {@link #REJECTED} desde el gateway, y aun si fuera
         * permanente {@code give-up-after} la acota y termina igual en {@code UNAVAILABLE}.
         */
        TOKEN(true),
        /** La respuesta del alumno esta en blanco: el Tema 07 no se llama, la rechazaria con 400. No reintentable. */
        BLANK_ANSWER(false),
        /**
         * {@code 200} con {@code ai_outcome: UNAVAILABLE} (o un valor desconocido, que se trata igual): la IA debia
         * corregir y no pudo, y no se guarda bajo la clave (D19/D20). Pasajera: se reintenta con la misma
         * {@code Idempotency-Key} hasta {@code give-up-after}. Solo llega como falla cuando la respuesta no trae
         * el veredicto sin IA ({@code correct} y {@code review_reason}); con el veredicto llega como
         * {@link AiUnavailable} y, al rendirse, queda la sugerencia sin IA en vez de {@code UNAVAILABLE}.
         */
        AI_UNAVAILABLE(true);

        /** Si conviene reintentar: una falla pasajera del Tema 07 o del transporte, no un error nuestro o del pedido. */
        private final boolean transientFailure;

        Failure(final boolean canRetry) {
            this.transientFailure = canRetry;
        }

        /**
         * El valor de la etiqueta de la metrica.
         *
         * @return el nombre en minusculas
         */
        public String tag() {
            return name().toLowerCase(Locale.ROOT);
        }

        /**
         * Si la respuesta tiene que seguir esperando y reintentarse (D17), en vez de quedar sin sugerencia.
         *
         * @return {@code true} para una falla pasajera (5xx, transporte o token)
         */
        public boolean retryable() {
            return transientFailure;
        }
    }
}
