package com.utn.tpi.roadmap.events.market;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.events.XpEventLimits;

import java.util.UUID;

/**
 * Payload de {@code CHEST_XP_CREDIT} en {@code market.events} (#476, DEC-033):
 * Mercado ya debitó el precio del cofre y pide acreditar el XP del premio.
 * No hay evento de respuesta, así que lo que no cumple este contrato va a la DLT.
 *
 * @param studentId alumno que compró el cofre
 * @param courseId cohorte de la orden (el {@code course_cohort_id} de Roadmap)
 * @param orderId id externo de la orden; idempotencia junto con el {@code event_id}
 * @param amount XP nominal del premio, sin multiplicadores
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record ChestXpCreditPayload(@JsonProperty("student_id") UUID studentId,
                                   @JsonProperty("course_id") UUID courseId,
                                   @JsonProperty("order_id") String orderId,
                                   @JsonProperty("amount") Long amount) {

    /** Largo de {@code xp_movement.reference_id}: el de un UUID con guiones. */
    public static final int MAX_ORDER_ID_LENGTH = 36;

    /**
     * Indica si el payload se puede acreditar tal cual.
     * @return true con alumno, cohorte, orden de hasta 36 caracteres y un XP
     *     entre 1 y {@link XpEventLimits#MAX_XP_PER_EVENT}
     */
    public boolean isComplete() {
        return studentId != null && courseId != null && hasValidOrderId() && hasValidAmount();
    }

    private boolean hasValidOrderId() {
        return orderId != null && !orderId.isBlank() && orderId.length() <= MAX_ORDER_ID_LENGTH;
    }

    /** Un premio de 0 XP no es un premio: el CHECK de la tabla también lo rechaza. */
    private boolean hasValidAmount() {
        return amount != null && amount > 0 && XpEventLimits.isValid(amount);
    }
}
