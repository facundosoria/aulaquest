package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.MessageSource;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Escucha los cambios de parámetros de Backoffice
 * ({@code docs/contracts/backoffice-par.md}). Ante
 * {@code GLOBAL_CONFIGURATION_CHANGED} invalida la clave de esa organización,
 * o la de todas si no trae {@code organization_id}: el próximo uso la pide.
 * Nunca frena el offset por un mensaje que no se puede procesar (§5.4);
 * con {@code app.kafka.enabled=false} (tests) no hay bean: se instancia a mano.
 */
@Component
@Slf4j
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ParRefreshListener {

    /** Cambio de configuración global publicado por Backoffice. */
    private static final String GLOBAL_CONFIGURATION_CHANGED = "GLOBAL_CONFIGURATION_CHANGED";

    /** Caché de parámetros a invalidar. */
    private final ParCatalogClient parameters;

    /** Textos de log externalizados ({@code agent.md} §3.7, RF-NFR-07). */
    private final MessageSource messages;

    /**
     * Crea el listener.
     * @param parCatalog cliente de parámetros con caché
     * @param messageSource fuente de mensajes para internacionalización
     */
    public ParRefreshListener(ParCatalogClient parCatalog, MessageSource messageSource) {
        this.parameters = parCatalog;
        this.messages = messageSource;
    }

    /**
     * Procesa un mensaje del topic {@code app.kafka.topics.backoffice} en
     * texto plano (contratos-kafka v3, §7): lo malformado lanza
     * {@link NonRetryableEventException} y va a la DLT; el tipo ajeno se
     * ignora y se confirma. Siempre confirma al terminar.
     * @param json texto JSON plano del mensaje
     * @param ack confirmación manual del offset
     */
    @KafkaListener(topics = "${app.kafka.topics.backoffice}", groupId = "${spring.kafka.consumer.group-id}")
    public void onMessage(String json, Acknowledgment ack) {
        EventParser.ParsedEnvelope envelope = EventParser.parse(json);
        if (GLOBAL_CONFIGURATION_CHANGED.equals(envelope.eventType())) {
            handleConfigurationChanged(envelope);
        } else {
            log.info(message("event.type-unknown", envelope.eventId(), envelope.eventType()));
        }
        ack.acknowledge();
    }

    /**
     * Invalida el PAR cambiado; versionado solo para el log.
     * @param envelope envelope ya validado
     */
    private void handleConfigurationChanged(EventParser.ParsedEnvelope envelope) {
        JsonNode payload = envelope.payload();
        JsonNode paramKey = payload.path("param_key");
        if (!paramKey.isTextual() || paramKey.asText().isBlank()) {
            log.warn(message("event.payload-invalid", envelope.eventId()));
            return;
        }
        // Dynamic keys have their own consumer and do not invalidate PAR values.
        if (paramKey.asText().startsWith("t10.")) {
            return;
        }
        log.info("Backoffice cambió {} (versión {}, organización {}): se invalida la caché",
                paramKey.asText(), payload.path("version").asText("?"),
                envelope.organizationId() == null ? "plataforma" : envelope.organizationId());
        parameters.invalidate(envelope.organizationId(), paramKey.asText());
    }

    private String message(String code, Object... args) {
        return messages.getMessage("error." + code, args, Locale.getDefault());
    }
}
