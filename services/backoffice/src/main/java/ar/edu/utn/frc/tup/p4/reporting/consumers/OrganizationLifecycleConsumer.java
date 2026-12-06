package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.repositories.OrganizationStatusRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Keeps a durable local view of organization lifecycle events from Users. */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrganizationLifecycleConsumer {

    /** Wire type of Users lifecycle envelopes. */
    private static final TypeReference<EventEnvelope<JsonNode>> ENVELOPE_TYPE = new TypeReference<>() { };
    /** Event that creates an organization and may carry its email domains. */
    private static final String ORGANIZATION_CREATED = "ORGANIZATION_CREATED";
    /** Camel case key of the allowed email domains in the creation payload. */
    private static final String ALLOWED_EMAIL_DOMAINS = "allowedEmailDomains";
    /** Snake case key of the allowed email domains in the creation payload. */
    private static final String ALLOWED_EMAIL_DOMAINS_SNAKE = "allowed_email_domains";
    /** Users producer identity in the shared event contract. */
    private static final String USERS_PRODUCER = "tema-01-users-service";
    /** Status associated with each organization lifecycle event. */
    private static final Map<String, String> STATUS_BY_EVENT = Map.of(
            ORGANIZATION_CREATED, "ACTIVE",
            "ORGANIZATION_SUSPENDED", "SUSPENDED",
            "ORGANIZATION_REACTIVATED", "ACTIVE");

    /** Mapper for the shared Kafka envelope. */
    private final ObjectMapper objectMapper;
    /** Durable organization lifecycle state. */
    private final OrganizationStatusRepository organizationStatusRepository;
    /** Idempotently seeds organization email-domain settings. */
    private final GlobalParameterService globalParameterService;
    /** Routes malformed lifecycle events to the topic DLT. */
    private final DeadLetterPublisher deadLetterPublisher;

    /**
     * Reads one event and updates the local state only when its identity agrees.
     * @param record Users Kafka record
     */
    @KafkaListener(topics = "${ingestion.topics.users-events:users.events}",
            groupId = "${ingestion.organization.consumer.group-id:backoffice-organization-status-v1}",
            properties = "auto.offset.reset=earliest")
    @Transactional
    public void onOrganizationEvent(ConsumerRecord<String, String> record) {
        EventEnvelope<JsonNode> envelope;
        try {
            envelope = objectMapper.readValue(record.value(), ENVELOPE_TYPE);
        } catch (JsonProcessingException exception) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(), "malformed lifecycle envelope");
            return;
        }
        String status = STATUS_BY_EVENT.get(envelope.eventType());
        if (status == null) {
            return;
        }
        JsonNode payload = envelope.payload();
        Header organizationHeader = record.headers().lastHeader("organization_id");
        String headerOrganization = organizationHeader == null || organizationHeader.value() == null
                ? null : new String(organizationHeader.value(), StandardCharsets.UTF_8);
        if (!USERS_PRODUCER.equals(envelope.producer()) || envelope.eventVersion() != 1
                || envelope.organizationId() == null || envelope.timestamp() == null
                || payload == null || !payload.isObject()
                || !envelope.organizationId().toString().equals(payload.path("organization_id").asText())
                || !envelope.organizationId().toString().equals(record.key())
                || headerOrganization != null && !envelope.organizationId().toString().equals(headerOrganization)
                || !status.equals(payload.path("status").asText())) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "inconsistent organization lifecycle event");
            return;
        }
        UUID organizationId = envelope.organizationId();
        // The lifecycle state never depends on the email domains: an organization whose
        // domains are missing or invalid is still active, so its ingestion is not
        // rejected.
        organizationStatusRepository.apply(organizationId, status, envelope.timestamp());
        if (ORGANIZATION_CREATED.equals(envelope.eventType())) {
            seedEmailDomains(record, payload, organizationId);
        }
    }

    /**
     * Seeds PAR-26 from the Users domains; without them it stays unrestricted. A
     * malformed list goes to the DLT while the lifecycle state stays applied.
     * @param record Users Kafka record
     * @param payload event payload
     * @param organizationId organization of the event
     */
    private void seedEmailDomains(ConsumerRecord<String, String> record, JsonNode payload, UUID organizationId) {
        JsonNode domainsNode = payload.has(ALLOWED_EMAIL_DOMAINS)
                ? payload.get(ALLOWED_EMAIL_DOMAINS) : payload.get(ALLOWED_EMAIL_DOMAINS_SNAKE);
        if (domainsNode == null || domainsNode.isNull()) {
            log.info("Organization {} created without allowed email domains; PAR-26 stays unrestricted",
                    organizationId);
            return;
        }
        if (!domainsNode.isArray()) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "allowed email domains must be an array");
            return;
        }
        for (JsonNode domainNode : domainsNode) {
            if (!domainNode.isTextual()) {
                deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                        "allowed email domains must contain strings");
                return;
            }
        }
        List<String> domains = objectMapper.convertValue(domainsNode,
                new TypeReference<>() { });
        // Validated before the transactional seed: an exception thrown through that
        // proxy would mark this listener's transaction rollback-only and undo the status.
        try {
            globalParameterService.validateOrganizationDomains(domains);
        } catch (InvalidParameterValueException exception) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "allowed email domains violate PAR-26 rules");
            return;
        }
        globalParameterService.initializeOrganizationDomains(organizationId, domains);
    }
}
