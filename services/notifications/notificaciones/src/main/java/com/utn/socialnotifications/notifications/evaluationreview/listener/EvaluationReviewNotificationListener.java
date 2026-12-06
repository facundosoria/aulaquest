package com.utn.socialnotifications.notifications.evaluationreview.listener;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.evaluationreview.service.EvaluationReviewNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consume {@code llm.events} y agrupa las notas de la IA en revisión en un aviso por docente y desafío.
 *
 * <p>Usa su propio grupo de consumidores: el listener de gobernanza y el de moderación leen el mismo
 * tópico y no deben competir por los mismos eventos. Filtra por tipo de evento en el servicio, así
 * que los demás eventos del tópico se ignoran sin efecto.</p>
 */
@Component
public class EvaluationReviewNotificationListener {

    /** Grupo de consumidores propio de los avisos al docente. */
    public static final String GROUP_ID = "tpi-notifications-evaluation-review";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(EvaluationReviewNotificationListener.class);

    /** Lector del sobre. */
    private final ObjectMapper objectMapper;

    /** Regla del aviso agrupado. */
    private final EvaluationReviewNotificationService service;

    /**
     * Crea el listener.
     *
     * @param mapper lector JSON del sobre.
     * @param notificationService regla del aviso agrupado.
     */
    public EvaluationReviewNotificationListener(final ObjectMapper mapper,
                                                  final EvaluationReviewNotificationService notificationService) {
        this.objectMapper = mapper;
        this.service = notificationService;
    }

    /**
     * Procesa un mensaje de {@code llm.events}.
     *
     * <p>Un mensaje que no se puede leer como sobre se descarta con log, igual que los que no son de
     * revisión de notas: reintentarlo no lo volvería legible.</p>
     *
     * @param payload JSON del sobre.
     * @param acknowledgment ACK manual de Kafka.
     */
    @KafkaListener(topics = "${app.kafka.topics.llm-events}", groupId = GROUP_ID)
    public void onLlmEvent(final String payload, final Acknowledgment acknowledgment) {
        EventEnvelope<?> envelope = read(payload);
        if (envelope != null) {
            service.handle(envelope);
        }
        acknowledgment.acknowledge();
    }

    /**
     * Lee el sobre.
     *
     * @param payload JSON recibido.
     * @return el sobre, o nulo si el JSON no se puede leer.
     */
    private EventEnvelope<?> read(final String payload) {
        try {
            return objectMapper.readValue(payload, EventEnvelope.class);
        } catch (JacksonException exception) {
            LOGGER.warn("Descartando mensaje de llm.events que no es un sobre válido", exception);
            return null;
        }
    }
}
