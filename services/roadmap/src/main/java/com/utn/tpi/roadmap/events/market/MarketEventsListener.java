package com.utn.tpi.roadmap.events.market;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.utn.tpi.roadmap.events.EventParser;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.XpEventLimits;
import com.utn.tpi.roadmap.services.ChestXpCreditService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.MessageSource;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Consume {@code market.events} (#476, DEC-033). De todo lo que publica Mercado
 * en ese tópico (compras, subastas, trueques, monedas de cofre) Roadmap solo
 * actúa sobre {@code CHEST_XP_CREDIT}; el resto se confirma sin efecto.
 *
 * <p><b>Productor:</b> el XP solo lo acredita un sobre con
 * {@code producer = market-service}. Cualquier otro emisor se confirma sin
 * efecto antes de leer el payload: sin este filtro, un servicio que publique
 * en el tópico podría sumarle XP a cualquier alumno.
 *
 * <p><b>Offset:</b> Mercado ya cobró el cofre y no hay evento de respuesta, así
 * que un pedido de XP nunca se confirma sin asentarlo. Un payload inválido o un
 * alumno sin matrícula lanzan {@link NonRetryableEventException} y el error
 * handler lo manda a {@code market.events.DLT} sin reintentos; un fallo
 * transitorio (la base caída) se reintenta. El sobre ya lo validó
 * {@code OrganizationEventRecordInterceptor}, que además fija la organización.
 *
 * <p>Con {@code app.kafka.enabled=false} (tests) no hay bean: se instancia a mano.
 */
@Component
@Slf4j
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class MarketEventsListener {

    /** Pedido de Mercado para acreditar el XP de un premio de cofre. */
    public static final String CHEST_XP_CREDIT = "CHEST_XP_CREDIT";

    /** Único emisor del que se acepta el XP de cofre (contrato de la issue #476). */
    public static final String MARKET_PRODUCER = "market-service";

    /** Asienta el premio en el ledger. */
    private final ChestXpCreditService chestXpCredits;

    /** Mapper estricto: {@code "150"} o {@code 150.5} no valen como XP. */
    private final ObjectMapper eventMapper;

    /** Textos de log externalizados (RF-NFR-07). */
    private final MessageSource messages;

    /**
     * Construye el consumidor.
     * @param service acreditación del XP de cofre
     * @param objectMapper mapper base de la aplicación
     * @param messageSource fuente de mensajes
     */
    public MarketEventsListener(ChestXpCreditService service, ObjectMapper objectMapper,
                                MessageSource messageSource) {
        this.chestXpCredits = service;
        this.messages = messageSource;
        this.eventMapper = strictMapper(objectMapper);
    }

    private static ObjectMapper strictMapper(ObjectMapper baseMapper) {
        ObjectMapper mapper = baseMapper.copy();
        mapper.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
        mapper.coercionConfigFor(LogicalType.Integer)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
        return mapper;
    }

    /**
     * Procesa un mensaje del tópico de Mercado.
     * @param json texto JSON plano del mensaje
     * @param ack confirmación manual del offset
     * @throws NonRetryableEventException si un {@code CHEST_XP_CREDIT} no se puede acreditar
     */
    @KafkaListener(topics = "${app.kafka.topics.market}",
            groupId = "${spring.kafka.consumer.group-id}",
            containerFactory = "kafkaListenerContainerFactory")
    public void onMessage(String json, Acknowledgment ack) {
        EventParser.ParsedEnvelope envelope = EventParser.parse(json);
        if (!MARKET_PRODUCER.equals(envelope.producer())) {
            log.warn(messages.getMessage("error.event.market-producer-ignored",
                    new Object[] {envelope.eventId(), envelope.producer(), envelope.eventType()},
                    Locale.getDefault()));
            ack.acknowledge();
            return;
        }
        if (CHEST_XP_CREDIT.equals(envelope.eventType())) {
            chestXpCredits.credit(envelope.eventId(), parsePayload(envelope));
        } else {
            log.debug("Evento {} de Mercado ignorado: eventType {}", envelope.eventId(), envelope.eventType());
        }
        ack.acknowledge();
    }

    private ChestXpCreditPayload parsePayload(EventParser.ParsedEnvelope envelope) {
        ChestXpCreditPayload payload;
        try {
            payload = eventMapper.convertValue(envelope.payload(), ChestXpCreditPayload.class);
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableEventException(invalidPayload(envelope), ex);
        }
        if (payload == null || !payload.isComplete()) {
            throw new NonRetryableEventException(invalidPayload(envelope));
        }
        return payload;
    }

    private String invalidPayload(EventParser.ParsedEnvelope envelope) {
        return messages.getMessage("error.event.chest-xp-payload-invalid",
                new Object[] {envelope.eventId(), XpEventLimits.MAX_XP_PER_EVENT}, Locale.getDefault());
    }
}
