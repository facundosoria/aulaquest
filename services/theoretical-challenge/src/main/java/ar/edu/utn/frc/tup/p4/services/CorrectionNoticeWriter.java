package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CorrectionHandoffSettings;
import ar.edu.utn.frc.tup.p4.events.CorrectionDueSoonPayload;
import ar.edu.utn.frc.tup.p4.events.CorrectionHandedToAiPayload;
import ar.edu.utn.frc.tup.p4.events.CorrectionWithoutSuggestionPayload;
import ar.edu.utn.frc.tup.p4.events.OutboxEventWriter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.UUID;

/**
 * HU96: escribe en el outbox los avisos al profesor, con los tipos y campos acordados con Social y
 * Notificaciones (Tema 11) el 18/10, en {@code notifications.events}.
 *
 * <p>Solo escribe: corre dentro de la transaccion de la tanda, asi las marcas de las respuestas y el aviso
 * se confirman juntos. La clave de Kafka es el profesor y cada fila tiene su {@code event_id} fijo, que
 * Notificaciones usa para no duplicar (HU96-CA4).</p>
 *
 * <p>El destinatario es el {@code author_id} del contenido, que trae el gateway. La politica de
 * Notificaciones lo lee como UUID: si no lo es, el aviso no se escribe y se registra un WARN.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CorrectionNoticeWriter {

    /** El preaviso: el plazo del profesor vence pronto (HU96-CA1). */
    public static final String DUE_SOON = "MANUAL_CORRECTION_DUE_SOON";

    /** Vencio el plazo y estas respuestas tienen una nota sugerida por la IA (HU96-CA2). */
    public static final String HANDED_TO_AI = "MANUAL_CORRECTION_HANDED_TO_AI";

    /** Vencio el plazo y estas respuestas no tienen una sugerencia usable (HU96-CA2). */
    public static final String WITHOUT_SUGGESTION = "MANUAL_CORRECTION_WITHOUT_SUGGESTION";

    /** El agregado de los avisos: el cuestionario. */
    static final String AGGREGATE_TYPE = "CONTENT";

    /** Formato de la fecha legible que pidio Notificaciones: sus plantillas no muestran la hora. */
    private static final DateTimeFormatter LABEL_FORMAT = DateTimeFormatter.ofPattern("dd/MM 'a las' HH:mm");

    /** Donde se escribe el aviso. */
    private final OutboxEventWriter outbox;

    /** El topico, la zona horaria y la ruta del front. */
    private final CorrectionHandoffSettings settings;

    /**
     * Una tanda de respuestas de un mismo profesor y cuestionario.
     *
     * @param recipientId    el {@code author_id} del contenido
     * @param challengeId    el desafio del motor
     * @param contentId      el cuestionario
     * @param organizationId HU112: the organization of the content, for the notice event
     */
    public record Audience(String recipientId, UUID challengeId, UUID contentId, UUID organizationId) {
    }

    /**
     * Escribe el preaviso de una tanda.
     *
     * @param audience     el profesor y el cuestionario
     * @param pendingCount cuantas respuestas esperan nota
     * @param teacherDueAt el plazo mas proximo de la tanda
     * @param now          el instante del barrido
     * @return el {@code event_id}, o vacio si el destinatario no es valido
     */
    public Optional<UUID> writeDueSoon(final Audience audience, final int pendingCount, final Instant teacherDueAt,
                                       final Instant now) {
        return recipient(audience).map(recipient -> write(DUE_SOON, audience, new CorrectionDueSoonPayload(
                recipient, challengeOf(audience), audience.contentId().toString(), settings.targetUrl(),
                pendingCount, teacherDueAt, label(teacherDueAt)), now));
    }

    /**
     * Escribe el aviso de las respuestas que pasaron a la IA con una sugerencia usable.
     *
     * @param audience      el profesor y el cuestionario
     * @param count         cuantas respuestas tienen sugerencia
     * @param editableUntil hasta cuando el profesor puede cambiarlas
     * @param now           el instante del barrido
     * @return el {@code event_id}, o vacio si el destinatario no es valido
     */
    public Optional<UUID> writeHandedToAi(final Audience audience, final int count, final Instant editableUntil,
                                          final Instant now) {
        return recipient(audience).map(recipient -> write(HANDED_TO_AI, audience, new CorrectionHandedToAiPayload(
                recipient, challengeOf(audience), audience.contentId().toString(), settings.targetUrl(),
                count, editableUntil, label(editableUntil)), now));
    }

    /**
     * Escribe el aviso de las respuestas que pasaron el plazo sin una sugerencia usable.
     *
     * @param audience      el profesor y el cuestionario
     * @param count         cuantas respuestas no tienen sugerencia
     * @param editableUntil hasta cuando el profesor puede corregirlas
     * @param now           el instante del barrido
     * @return el {@code event_id}, o vacio si el destinatario no es valido
     */
    public Optional<UUID> writeWithoutSuggestion(final Audience audience, final int count, final Instant editableUntil,
                                                 final Instant now) {
        return recipient(audience).map(recipient -> write(WITHOUT_SUGGESTION, audience,
                new CorrectionWithoutSuggestionPayload(recipient, challengeOf(audience),
                        audience.contentId().toString(), settings.targetUrl(), count, editableUntil,
                        label(editableUntil)), now));
    }

    /**
     * La fecha legible en la zona configurada.
     *
     * @param instant el instante
     * @return por ejemplo {@code "20/10 a las 12:00"}
     */
    String label(final Instant instant) {
        return LABEL_FORMAT.format(instant.atZone(settings.labelZone()));
    }

    // Un cuestionario sin desafio manda null, no el texto "null" (String.valueOf lo convertia).
    private static String challengeOf(final Audience audience) {
        return audience.challengeId() == null ? null : audience.challengeId().toString();
    }

    private UUID write(final String eventType, final Audience audience, final Object payload, final Instant now) {
        return outbox.write(new OutboxEventWriter.PendingEvent(audience.organizationId(), eventType, AGGREGATE_TYPE,
                audience.contentId().toString(), audience.recipientId(), payload, now),
                settings.notificationsTopic()).getEventId();
    }

    private Optional<String> recipient(final Audience audience) {
        if (audience.recipientId() != null) {
            try {
                return Optional.of(UUID.fromString(audience.recipientId()).toString());
            } catch (IllegalArgumentException ex) {
                log.debug("[HU96] Destinatario invalido", ex);
            }
        }
        log.warn("[HU96] El autor del contenido no es un UUID: no se escribe el aviso | contentId={}",
                audience.contentId());
        return Optional.empty();
    }
}
