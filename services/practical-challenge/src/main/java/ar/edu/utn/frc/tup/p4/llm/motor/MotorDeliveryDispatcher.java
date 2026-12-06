package ar.edu.utn.frc.tup.p4.llm.motor;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusKafkaConfiguration;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusProperties;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventWire;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/** Orders committed announcements, results and corrections. */
@Component
@Slf4j
@SuppressWarnings("PMD.CommentSize")
@ConditionalOnProperty(prefix = "app.llm.motor", name = "enabled", havingValue = "true")
public class MotorDeliveryDispatcher {
    /** Announcement kind and logical identity. */
    private static final String ANNOUNCEMENT = "ANNOUNCEMENT";
    /** Final technical correction kind. */
    private static final String CORRECTION = "CORRECTION";
    /** Maximum rows per dispatch. */
    private static final int BATCH_SIZE = 50;
    /** HTTP response timeout in seconds. */
    private static final int READ_TIMEOUT_SECONDS = 10;
    /** Interrupted dispatch retry delay. */
    private static final int INTERRUPTED_DELAY_SECONDS = 30;
    /** Maximum automatic backoff. */
    private static final int MAX_BACKOFF_SECONDS = 300;
    /** Initial retry delay. */
    private static final int INITIAL_BACKOFF_SECONDS = 5;
    /** Bounds exponential shift before overflow. */
    private static final int MAX_BACKOFF_SHIFT = 6;
    /** Durable notification repository. */
    private final MotorDeliveryRepository repository;
    /** Transactional delivery transitions. */
    private final MotorDeliveryStore store;
    /** Bounded Gateway HTTP client. */
    private final RestClient http;
    /** Existing client-credentials token provider. */
    private final ServiceTokenClient tokens;
    /** Explicit Motor integration configuration. */
    private final MotorAiProperties properties;
    /** Platform producer, absent when disabled. */
    private final ObjectProvider<KafkaTemplate<String, String>> kafka;
    /** Platform topic and producer identity. */
    private final PlatformEventBusProperties bus;

    /** Creates the bounded dispatcher.
     * @param notificationRepository durable outbox
     * @param deliveryStore state transitions
     * @param gatewayHttp Gateway client
     * @param serviceTokens M2M tokens
     * @param motorProperties integration configuration
     * @param platformKafka Kafka producer provider
     * @param eventBus platform bus configuration
     */
    public MotorDeliveryDispatcher(MotorDeliveryRepository notificationRepository, MotorDeliveryStore deliveryStore,
            @Qualifier("gatewayRestClient") RestClient gatewayHttp, ServiceTokenClient serviceTokens, MotorAiProperties motorProperties,
            @Qualifier(PlatformEventBusKafkaConfiguration.TEMPLATE_BEAN_NAME)
            ObjectProvider<KafkaTemplate<String, String>> platformKafka, PlatformEventBusProperties eventBus) {
        this.repository = notificationRepository;
        this.store = deliveryStore;
        var requestFactory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(READ_TIMEOUT_SECONDS));
        // The outbox owns retries; automatic Retry-After sleep would stall the batch.
        this.http = gatewayHttp.mutate().requestFactory(requestFactory).build();
        this.tokens = serviceTokens;
        this.properties = motorProperties;
        this.kafka = platformKafka;
        this.bus = eventBus;
    }

    /** Bounded batch, no transaction spans HTTP or broker acknowledgement. */
    @Scheduled(fixedDelayString = "${app.llm.motor.interval:2s}")
    public void dispatch() {
        repository.findReady(Instant.now(), org.springframework.data.domain.PageRequest.of(0, BATCH_SIZE))
                .forEach(this::send);
    }

    private void send(MotorDeliveryEntity row) {
        if (!ANNOUNCEMENT.equals(row.getKind()) && !announcementDelivered(row)
                && !(CORRECTION.equals(row.getKind()) && repository.findLlmDisabledAttempt(row.getAttemptId()).isPresent())) {
            return;
        }
        try {
            if (CORRECTION.equals(row.getKind())) {
                publishCorrection(row);
            } else {
                try {
                    post(row);
                } catch (HttpClientErrorException.Unauthorized unauthorized) {
                    tokens.invalidate(properties.getAudience(), properties.getScope(), row.getOrganizationId());
                    post(row);
                }
            }
            store.delivered(row.getId());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            store.failed(row.getId(), "INTERRUPTED", false, Instant.now().plusSeconds(INTERRUPTED_DELAY_SECONDS));
        } catch (RestClientResponseException failure) {
            int status = failure.getStatusCode().value();
            boolean blocked = failure.getStatusCode().is4xxClientError()
                    && status != org.springframework.http.HttpStatus.REQUEST_TIMEOUT.value()
                    && status != org.springframework.http.HttpStatus.TOO_MANY_REQUESTS.value();
            String retryAfter = failure.getResponseHeaders() == null ? null
                    : failure.getResponseHeaders().getFirst("Retry-After");
            fail(row, "HTTP_" + status, blocked, retryDelay(row, retryAfter));
        } catch (Exception failure) {
            fail(row, "TRANSPORT_FAILURE", false, retryDelay(row, null));
        }
    }

    private void fail(MotorDeliveryEntity row, String code, boolean blocked, Duration delay) {
        store.failed(row.getId(), code, blocked, Instant.now().plus(delay));
        log.warn("Motor delivery {} for attempt {} failed: {}", row.getId(), row.getAttemptId(), code);
    }
    private boolean announcementDelivered(MotorDeliveryEntity row) {
        return repository.findByAttemptIdAndIdentityKey(row.getAttemptId(), ANNOUNCEMENT)
                .filter(announcement -> "DELIVERED".equals(announcement.getStatus())).isPresent();
    }

    private void post(MotorDeliveryEntity row) {
        var response = http.post().uri(properties.getPath() + "?organization_id={organizationId}",
                        row.getAttemptId(), row.getOrganizationId())
                .header("Authorization", "Bearer " + tokens.token(properties.getAudience(), properties.getScope(),
                        row.getOrganizationId()))
                .header("X-Request-Id", row.getRequestId()).header("traceparent", row.getTraceparent())
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body(row.getBody()).retrieve().toBodilessEntity();
        if (response.getStatusCode().value() != org.springframework.http.HttpStatus.OK.value()) {
            throw new IllegalStateException("Motor did not confirm durable receipt");
        }
    }

    private void publishCorrection(MotorDeliveryEntity row) throws java.util.concurrent.ExecutionException,
            InterruptedException, java.util.concurrent.TimeoutException {
        KafkaTemplate<String, String> template = kafka.getIfAvailable();
        if (template == null) {
            throw new IllegalStateException("Platform Kafka is disabled");
        }
        if (row.getOrganizationId() == null) {
            throw new IllegalStateException("Cannot publish a Motor correction without an organization");
        }
        ProducerRecord<String, String> record = new ProducerRecord<>(bus.getTopic(), row.getAttemptId(),
                PlatformEventWire.withOrganization(row.getBody(), row.getOrganizationId()));
        header(record, PlatformEventWire.ORGANIZATION_ID, row.getOrganizationId().toString());
        header(record, "X-Request-Id", row.getRequestId());
        header(record, "traceparent", row.getTraceparent());
        template.send(record).get(bus.getSendTimeoutMs(), TimeUnit.MILLISECONDS);
    }

    private void header(ProducerRecord<String, String> record, String name, String value) {
        record.headers().add(new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8)));
    }

    private Duration retryDelay(MotorDeliveryEntity row, String retryAfter) {
        long delay = Math.min(MAX_BACKOFF_SECONDS,
                (long) INITIAL_BACKOFF_SECONDS << Math.min(row.getAttempts(), MAX_BACKOFF_SHIFT));
        if (retryAfter != null) {
            try {
                delay = Math.max(delay, Long.parseLong(retryAfter));
            } catch (NumberFormatException ignored) {
                try {
                    var retryAt = java.time.ZonedDateTime.parse(retryAfter,
                            java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                    delay = Math.max(delay, Duration.between(Instant.now(), retryAt).getSeconds());
                } catch (java.time.format.DateTimeParseException invalid) {
                    delay = Math.max(delay, INITIAL_BACKOFF_SECONDS);
                }
            }
        }
        return Duration.ofSeconds(Math.min(delay, Integer.MAX_VALUE));
    }
}
