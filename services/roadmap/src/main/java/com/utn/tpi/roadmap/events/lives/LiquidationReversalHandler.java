package com.utn.tpi.roadmap.events.lives;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.events.EventParser;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.services.AttemptReversalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Decide si la respuesta de Accounting a un {@code CHALLENGE_REVERSED}
 * descuenta la XP del intento: sí con {@code LIQUIDATION_REVERSED} y con el
 * rechazo {@code NOTHING_TO_REVERSE}, que es una reversión válida sin nada
 * que devolver (los {@code LLM}, por ejemplo). Otro rechazo no toca la XP.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class LiquidationReversalHandler {

    /** Accounting aplicó la reversión. */
    private static final String REVERSED = "LIQUIDATION_REVERSED";

    /** Accounting rechazó la reversión. */
    private static final String REJECTED = "LIQUIDATION_REVERSAL_REJECTED";

    /** Único rechazo que igual descuenta la XP. */
    private static final String NOTHING_TO_REVERSE = "NOTHING_TO_REVERSE";

    /** Descuenta la XP del intento. */
    private final AttemptReversalService reversals;

    /** Mapper de la aplicación para tipar el payload. */
    private final ObjectMapper objectMapper;

    /** Textos de log externalizados. */
    private final MessageSource messages;

    /**
     * Indica si el evento es una respuesta a un pedido de reversión.
     *
     * @param eventType tipo del evento
     * @return true si le corresponde a este handler
     */
    public boolean handles(String eventType) {
        return REVERSED.equals(eventType) || REJECTED.equals(eventType);
    }

    /**
     * Aplica la respuesta de Accounting.
     *
     * @param envelope respuesta ya parseada
     * @throws NonRetryableEventException si el payload no identifica el intento
     */
    public void apply(EventParser.ParsedEnvelope envelope) {
        // El motivo se mira antes de tipar: REVERSAL_DATA_MISMATCH puede traer
        // campos inválidos, y un rechazo sin efecto no debe llegar a la DLT.
        String reason = envelope.payload().path("reason").asText();
        if (REJECTED.equals(envelope.eventType()) && !NOTHING_TO_REVERSE.equals(reason)) {
            log.debug(messages.getMessage("error.event.reversal-rejected-ignored",
                    new Object[] {envelope.eventId(), reason}, Locale.getDefault()));
            return;
        }
        reversals.reverse(envelope.eventId(), readPayload(envelope));
    }

    private LiquidationReversalPayload readPayload(EventParser.ParsedEnvelope envelope) {
        LiquidationReversalPayload payload;
        try {
            payload = objectMapper.convertValue(envelope.payload(), LiquidationReversalPayload.class);
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableEventException("Payload " + envelope.eventType() + " " + envelope.eventId()
                    + " ilegible", ex);
        }
        if (payload == null || !payload.isComplete()) {
            throw new NonRetryableEventException(
                    "Payload " + envelope.eventType() + " sin alumno, curso o intento: " + envelope.eventId());
        }
        return payload;
    }
}
