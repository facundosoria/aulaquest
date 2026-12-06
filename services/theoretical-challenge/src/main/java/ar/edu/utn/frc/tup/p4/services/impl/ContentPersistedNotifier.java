package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.events.OutboxEventWriter;
import ar.edu.utn.frc.tup.p4.events.PlatformEventProperties;
import ar.edu.utn.frc.tup.p4.events.TheoreticalContentPersistedPayload;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * HU64 CA2: avisa al motor que un desafio ya tiene contenido.
 *
 * <p>Lo usan la composicion (HU14) y la copia del marketplace (HU89): las dos crean el primer
 * contenido de un desafio. Se escribe en el outbox en la misma transaccion que el contenido, para
 * que no quede un contenido sin aviso ni un aviso sin contenido.</p>
 */
@Component
@RequiredArgsConstructor
public class ContentPersistedNotifier {

    /** El outbox transaccional de eventos. */
    private final OutboxEventWriter outbox;

    /** El nombre del tipo de evento. */
    private final PlatformEventProperties events;

    /**
     * Escribe {@code THEORETICAL_CONTENT_PERSISTED} para el contenido recien guardado.
     *
     * @param content el primer contenido del desafio, ya guardado
     */
    public void contentPersisted(final ContentEntity content) {
        final String challengeId = content.getChallengeId().toString();
        outbox.write(new OutboxEventWriter.PendingEvent(
                content.getOrganizationId(),
                events.getTheoreticalContentPersistedEventType(),
                "CONTENT",
                content.getId().toString(),
                challengeId,
                new TheoreticalContentPersistedPayload(challengeId, content.getId().toString()),
                content.getCreatedAt()));
    }
}
