package ar.edu.utn.frc.tup.p4.events;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * HU66 CA1: escucha el topico de la plataforma. Apagado por defecto: hoy el broker no
 * publica un listener alcanzable desde la red de Tailscale (docs/kafka-contract.md de
 * tpi-system-compose), y un bootstrap que no resuelve puede frenar el arranque.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.events.consumer.enabled", havingValue = "true")
public class PlatformEventListener {

    /** Lo que hace el trabajo; aca solo se recibe. */
    private final AttemptExpiredHandler handler;

    /** Baja definitiva del desafio informada por el Motor. */
    private final ChallengeArchivedHandler archived;

    /**
     * Cada mensaje del topico, como texto.
     *
     * <p>HU112: the {@code organization_id} header, if the producer sends it, goes with the envelope; the handler
     * requires both to agree.</p>
     *
     * @param value        el sobre en JSON
     * @param organization the {@code organization_id} header, or {@code null}
     */
    @KafkaListener(topics = "${app.events.topic}", groupId = "${spring.application.name}")
    public void onMessage(@Payload final String value,
                          @Header(name = OutboxEventPublisher.ORGANIZATION_HEADER, required = false)
                          final String organization) {
        handler.handle(value, organization);
        archived.handle(value, organization);
    }
}
