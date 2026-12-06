package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.AbstractMessageListenerContainer;
import org.springframework.stereotype.Component;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Kafka Testcontainers integration suite (US-138 T07, tasks.md Phase 19;
 * design Testing Strategy "Kafka" row). A test-scope fake Accounting
 * counterparty answers the hold commands and {@code ITEM_CONFIRMED} using the
 * same outcome mapping as the mock sentinel table, so the full saga can be
 * driven end to end over a real broker. {@code disabledWithoutDocker = true}:
 * this suite is skipped, not failed, on an environment without a Docker
 * daemon. Also covers, over the real transport: redelivery of the same
 * {@code HOLD_CREATED} and {@code ITEM_CREDITED} {@code eventId} on
 * {@code accounting.events}; poison messages landing in {@code .DLT} without
 * blocking the partition; and a broker outage causing no data loss (the outbox row
 * stays unprocessed while the broker is paused, and the relay resumes
 * delivery once it comes back).
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@TestPropertySource(properties = {
        "market.messaging.transport=kafka",
        "market.messaging.relay.interval-ms=200",
        "spring.kafka.consumer.auto-offset-reset=earliest"
})
@Import(KafkaSagaIntegrationTest.FakeCounterpartyConfig.class)
@DisplayName("US-138 T07: Kafka-transport saga — happy path, redelivery, DLQ, broker outage")
class KafkaSagaIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration BROKER_OUTAGE_AWAIT_TIMEOUT = Duration.ofSeconds(30);
    private static final String EVENT_TYPE_ITEM_PROVISION_REQUESTED = "ITEM_PROVISION_REQUESTED";
    private static final String EVENT_TYPE_ITEM_CONFIRMED = "ITEM_CONFIRMED";
    private static final int SHIELD_CHARGES = 3;
    private static final String EVENT_TYPE_HOLD_CONFIRM_REQUESTED = "HOLD_CONFIRM_REQUESTED";
    private static final String EVENT_TYPE_HOLD_CREATE_REQUESTED = "HOLD_CREATE_REQUESTED";

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka:3.7.0").asCompatibleSubstituteFor("confluentinc/cp-kafka"));

    @org.springframework.test.context.DynamicPropertySource
    static void kafkaProperties(org.springframework.test.context.DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private GatewayCourseLifeParametersClient courseLifeParametersClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
        when(courseLifeParametersClient.getMaxLives(anyString())).thenReturn(3);
    }

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private FakeCounterparty fakeCounterparty;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;

    @Autowired
    private CommonErrorHandler sharedErrorHandler;

    /**
     * Test-scope fake counterparty for the hold commands on
     * {@code accounting.events} and {@code ITEM_CONFIRMED} on
     * {@code market.events}: replies on {@code accounting.events} using the
     * mock sentinel outcome rules (design "Mock sentinel -> reply"), so the
     * full saga reaches {@code CONFIRMED} over a real broker.
     */
    @TestConfiguration
    @ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
    static class FakeCounterpartyConfig {

        @Bean
        FakeCounterparty fakeCounterparty(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
            return new FakeCounterparty(kafkaTemplate, objectMapper);
        }

        @Bean
        @Primary
        ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient bankHoldQueryClient() {
            return new MockBankHoldQueryClient();
        }
    }

    /**
     * Fake Accounting counterparty. Always grants the hold and answers
     * {@code ITEM_CONFIRMED} with {@code ITEM_CREDITED}, so the happy path
     * reaches {@code CONFIRMED} in exactly one {@code PURCHASE_CONFIRMED}
     * publish. Also captures the raw JSON of its most recent
     * {@code HOLD_CREATED} and {@code ITEM_CREDITED} replies, so tests can
     * redeliver the exact same {@code eventId} a second time to prove dedupe
     * (KD7).
     */
    @Component
    static class FakeCounterparty {

        private final KafkaTemplate<String, String> kafkaTemplate;
        private final ObjectMapper objectMapper;
        private volatile String lastHoldCreatedMessage;
        private volatile String lastItemCreditedMessage;

        FakeCounterparty(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
            this.kafkaTemplate = kafkaTemplate;
            this.objectMapper = objectMapper;
        }

        @KafkaListener(topics = "${market.messaging.topics.accounting-holds-commands:accounting.events}",
                groupId = "fake-accounting")
        void onHoldCommand(String message) throws Exception {
            var envelope = objectMapper.readTree(message);
            String eventId = envelope.get("event_id").asText();
            String eventType = envelope.get("event_type").asText();
            String reply;
            if ("HOLD_CREATE_REQUESTED".equals(eventType)) {
                String holdOrderId = envelope.get("payload").get("order_id").asText();
                UUID.fromString(holdOrderId);
                String studentId = envelope.get("payload").get("student_id").asText();
                if (MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID.equalsIgnoreCase(studentId)) {
                    reply = holdEventEnvelope("HOLD_REJECTED", eventId, null, null, "INSUFFICIENT_FUNDS",
                            "[FAKE] insufficient funds", null);
                } else {
                    reply = holdEventEnvelope("HOLD_CREATED", eventId, "hld-fake-" + eventId, Instant.now()
                            .plusSeconds(300), null, null, null);
                    lastHoldCreatedMessage = reply;
                }
            } else if ("HOLD_CONFIRM_REQUESTED".equals(eventType)) {
                reply = holdEventEnvelope("HOLD_CONFIRMED", eventId, null, null, null, null,
                        new java.math.BigDecimal("350.00"));
            } else if ("HOLD_RELEASE_REQUESTED".equals(eventType)) {
                reply = holdEventEnvelope("HOLD_RELEASED", eventId, null, null, null, null, null);
            } else {
                return;
            }
            kafkaTemplate.send("accounting.events", "fake-student", reply);
        }

        @KafkaListener(topics = "${market.messaging.topics.order-events:market.events}",
                groupId = "fake-accounting-market")
        void onMarketEvent(String message) throws Exception {
            var envelope = objectMapper.readTree(message);
            String eventType = envelope.path("event_type").asText();
            if ("ITEM_CONFIRMED".equals(eventType)) {
                var payload = envelope.path("payload");
                String orderIdUuid = payload.path("order_id").asText();
                String studentId = payload.path("student_id").asText();
                String courseId = payload.has("course_id") ? payload.path("course_id").asText() : COURSE_ID;
                String itemName = payload.has("item_name") ? payload.path("item_name").asText() : "Escudo";
                String itemTypeStr = payload.has("item_type") ? payload.path("item_type").asText() : "SHIELD";
                ItemType itemType = ItemType.valueOf(itemTypeStr);
                String itemInstanceId = "item-fake-" + UUID.randomUUID();

                ItemCreditedPayloadDto replyPayload = new ItemCreditedPayloadDto(
                        studentId, courseId, itemInstanceId, itemName, itemType, orderIdUuid);
                EventEnvelope<ItemCreditedPayloadDto> reply = EventEnvelope.of(
                        "ITEM_CREDITED", "accounting-service", replyPayload)
                        .withOrganization(TestOrganizations.ORG_A);
                String replyJson = objectMapper.writeValueAsString(reply);
                lastItemCreditedMessage = replyJson;
                kafkaTemplate.send("accounting.events", "fake-student", replyJson);
            }
        }

        private String holdEventEnvelope(String eventType, String correlationId, String holdId,
                Instant expiresAt, String reason, String message, java.math.BigDecimal amount) throws Exception {
            HoldEventDto payload = new HoldEventDto(correlationId, holdId, expiresAt, reason, message, amount);
            EventEnvelope<HoldEventDto> envelope = EventEnvelope.of(eventType, "accounting-service", payload)
                    .withOrganization(TestOrganizations.ORG_A);
            return objectMapper.writeValueAsString(envelope);
        }
    }

    private Long persistOfferId() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .charges(SHIELD_CHARGES)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .active(true)
                .deleted(false)
                .build();
        return offerRepository.save(offer).getId();
    }

    private Long createOrder(String studentId) {
        Long offerId = persistOfferId();
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-" + studentId + "-" + System.nanoTime())
                .build();
        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, studentId, request);
        return Long.valueOf(response.getOrderId());
    }

    private long countOutboxRows(Long orderId, String eventType) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId()) && eventType.equals(row.getEventType()))
                .count();
    }

    private static KafkaConsumer<String, String> newRawConsumer(String groupId) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return new KafkaConsumer<>(props);
    }

    private void assertOrderReachesConfirmed(Long orderId) {
        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        });
    }

    @Test
    @DisplayName("LIFE_PURCHASE_REJECTED on accounting.events marks a confirmed life order SETTLED_UNCREDITED once, "
            + "even if redelivered, over the real Kafka transport (US-6268 T04)")
    void lifePurchaseRejected_shouldMarkOrderSettledUncredited_overKafkaTransport() throws Exception {
        Long offerId = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-life")
                .itemType(ItemType.LIFE)
                .customName("Vida extra")
                .coinPrice(100)
                .livesGranted(1)
                .active(true)
                .deleted(false)
                .build()).getId();
        Long orderId = Long.valueOf(purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, "usr-student-kafka-life",
                PurchaseOrderRequestDto.builder().offerId(offerId).idempotencyKey("idemp-life-" + System.nanoTime())
                        .build()).getOrderId());
        assertOrderReachesConfirmed(orderId);
        await().atMost(AWAIT_TIMEOUT).until(() -> countOutboxRows(orderId, "LIFE_PURCHASE_CONFIRMED") == 1);
        var lifeRow = outboxEventRepository.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId())
                        && "LIFE_PURCHASE_CONFIRMED".equals(row.getEventType()))
                .findFirst().orElseThrow();
        var lifeEnvelope = new ObjectMapper().readTree(lifeRow.getPayload());
        var lifePayload = lifeEnvelope.get("payload");
        String rejection = """
                {"event_id":"%s","event_type":"LIFE_PURCHASE_REJECTED","event_version":1,
                 "timestamp":"2026-10-04T12:00:00Z","producer":"tema-08-accounting-service",
                 "organization_id":"%s",
                 "payload":{"correlation_id":"%s","order_id":"%s","student_id":"%s","course_id":"%s",
                            "quantity":1,"reason":"ACCOUNT_INACTIVE","message":"La cuenta está inactiva"}}
                """.formatted(UUID.randomUUID(), TestOrganizations.ORG_A, lifeEnvelope.get("event_id").asText(),
                lifePayload.get("order_id").asText(), lifePayload.get("student_id").asText(),
                lifePayload.get("course_id").asText());

        kafkaTemplate.send("accounting.events", lifePayload.get("student_id").asText(), rejection);
        kafkaTemplate.send("accounting.events", lifePayload.get("student_id").asText(), rejection);

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(reloaded.isSettledUncredited()).isTrue();
            assertThat(reloaded.getUncreditedReason())
                    .isEqualTo(ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason.ACCOUNT_INACTIVE);
        });
    }

    @Test
    @DisplayName("createOrder: the happy path reaches CONFIRMED over the real Kafka transport")
    void createOrder_shouldReachConfirmed_overKafkaTransport() {
        Long orderId = createOrder("usr-student-kafka");

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(reloaded.getHoldId()).isNotNull();
        });
    }

    /**
     * Replays the insufficient-funds sentinel of
     * {@code PurchaseOrderFullSagaIntegrationTest} against the real Kafka
     * transport, with the fake counterparty above answering the same
     * sentinel {@code studentId} with the equivalent wire reply.
     */
    @Test
    @DisplayName("createOrder: the insufficient-funds sentinel's full saga eventually ends at "
            + "REJECTED_INSUFFICIENT_FUNDS, replayed over the real Kafka transport")
    void createOrder_shouldReachRejectedInsufficientFunds_forInsufficientFundsSentinel_overKafkaTransport() {
        Long orderId = createOrder(MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID);

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.REJECTED_INSUFFICIENT_FUNDS);
            assertThat(reloaded.getHoldId()).isNull();
        });
    }

    @Test
    @DisplayName("accounting.events: redelivering the same eventId causes no second transition "
            + "(no duplicate ITEM_CONFIRMED)")
    void redelivery_ofHoldCreatedEvent_shouldCauseNoSecondTransition() {
        Long orderId = createOrder("usr-student-redelivery-hold");

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(countOutboxRows(orderId, EVENT_TYPE_ITEM_CONFIRMED)).isEqualTo(1));

        String capturedHoldCreated = fakeCounterparty.lastHoldCreatedMessage;
        assertThat(capturedHoldCreated).isNotNull();

        kafkaTemplate.send("accounting.events", "fake-student", capturedHoldCreated);

        assertOrderReachesConfirmed(orderId);
        assertThat(countOutboxRows(orderId, EVENT_TYPE_ITEM_CONFIRMED)).isEqualTo(1);
    }

    @Test
    @DisplayName("accounting.events: redelivering the same ITEM_CREDITED eventId causes no second transition "
            + "(no duplicate confirm-request command)")
    void redelivery_ofItemCreditedEvent_shouldCauseNoSecondTransition() {
        Long orderId = createOrder("usr-student-redelivery-item-credited");

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(countOutboxRows(orderId, EVENT_TYPE_HOLD_CONFIRM_REQUESTED)).isEqualTo(1));

        String capturedItemCredited = fakeCounterparty.lastItemCreditedMessage;
        assertThat(capturedItemCredited).isNotNull();

        kafkaTemplate.send("accounting.events", "fake-student", capturedItemCredited);

        assertOrderReachesConfirmed(orderId);
        assertThat(countOutboxRows(orderId, EVENT_TYPE_HOLD_CONFIRM_REQUESTED)).isEqualTo(1);
    }

    private void assertPoisonMessageLandsInDltWithoutBlockingPartition(String topic, String studentId)
            throws Exception {
        String dltTopic = topic + ".DLT";
        String poison = "not valid json - poison-" + System.nanoTime();
        List<String> observedDltValues = new CopyOnWriteArrayList<>();
        double malformedBefore = deadLetters(topic, "MALFORMED");

        try (KafkaConsumer<String, String> dltConsumer = newRawConsumer("dlt-capture-" + System.nanoTime())) {
            dltConsumer.subscribe(List.of(dltTopic));
            kafkaTemplate.send(topic, "poison-key", poison);

            await().atMost(AWAIT_TIMEOUT).until(() -> {
                ConsumerRecords<String, String> records = dltConsumer.poll(Duration.ofMillis(300));
                records.forEach(record -> observedDltValues.add(record.value()));
                return observedDltValues.contains(poison);
            });
        }

        // a record that reached the DLT is counted once, as MALFORMED, on its topic
        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(deadLetters(topic, "MALFORMED")).isEqualTo(malformedBefore + 1));

        // the partition is not blocked: a legitimate order started right after still reaches CONFIRMED
        Long orderId = createOrder(studentId);
        assertOrderReachesConfirmed(orderId);
    }

    private double deadLetters(String topic, String reason) {
        return meterRegistry.get("market.kafka.dead_letters").tag("topic", topic).tag("reason", reason).counter()
                .count();
    }

    @Test
    @DisplayName("accounting.events runs on the dedicated factory with its own handler, "
            + "courses.events keeps the shared one")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void listenerContainers_shouldUseTheDedicatedFactoryOnlyForAccountingEvents() {
        List<AbstractMessageListenerContainer> containers = listenerRegistry.getListenerContainers().stream()
                .map(AbstractMessageListenerContainer.class::cast).toList();
        // The fake counterparty also listens on accounting.events (group fake-accounting, default factory).
        AbstractMessageListenerContainer accounting = containers.stream()
                .filter(container -> List.of(container.getContainerProperties().getTopics())
                        .contains("accounting.events") && "market-service".equals(container.getGroupId()))
                .findFirst().orElseThrow();
        AbstractMessageListenerContainer courses = containers.stream()
                .filter(container -> List.of(container.getContainerProperties().getTopics())
                        .contains("courses.events")).findFirst().orElseThrow();

        assertThat(accounting.getCommonErrorHandler()).isNotSameAs(sharedErrorHandler);
        assertThat(courses.getCommonErrorHandler()).isSameAs(sharedErrorHandler);
    }

    @Test
    @DisplayName("accounting.events: a malformed message lands in the DLT without blocking the partition "
            + "(closes Phase 19)")
    void poisonMessage_onAccountingHoldsEvents_shouldLandInDltWithoutBlockingPartition() throws Exception {
        assertPoisonMessageLandsInDltWithoutBlockingPartition("accounting.events",
                "usr-student-after-poison-accounting");
    }

    @Test
    @DisplayName("accounting.events: self-published commands with producer market-service are discarded "
            + "with 0 messages landing in DLT (US-5193 T03, DEC-008)")
    void selfPublishedCommands_onAccountingEvents_shouldBeDiscardedWithZeroDltMessages() throws Exception {
        String topic = "accounting.events";
        String dltTopic = topic + ".DLT";
        List<String> observedDltValues = new CopyOnWriteArrayList<>();

        String[] commandTypes = {
                "HOLD_CREATE_REQUESTED",
                "HOLD_INCREASE_REQUESTED",
                "HOLD_CONFIRM_REQUESTED",
                "HOLD_RELEASE_REQUESTED"
        };

        try (KafkaConsumer<String, String> dltConsumer = newRawConsumer("dlt-capture-self-" + System.nanoTime())) {
            dltConsumer.subscribe(List.of(dltTopic));

            for (String commandType : commandTypes) {
                String payload = "HOLD_INCREASE_REQUESTED".equals(commandType)
                        ? "{\"hold_id\":\"hld-1\",\"new_total_amount\":500.00}"
                        : "{\"order_id\":\"" + UUID.randomUUID()
                                + "\",\"student_id\":\"fake-student\",\"amount\":100.00}";
                String selfMessage = String.format("{\"event_id\":\"%s\",\"event_type\":\"%s\",\"event_version\":1,"
                        + "\"timestamp\":\"2026-10-04T12:00:00Z\",\"producer\":\"market-service\",\"payload\":%s}",
                        UUID.randomUUID(), commandType, payload);
                kafkaTemplate.send(topic, "self-key", selfMessage);
            }

            // Canary poison message proves the partition was processed by the listener
            String canaryPoison = "canary-poison-" + System.nanoTime();
            kafkaTemplate.send(topic, "self-key", canaryPoison);

            await().atMost(AWAIT_TIMEOUT).until(() -> {
                ConsumerRecords<String, String> records = dltConsumer.poll(Duration.ofMillis(300));
                records.forEach(record -> observedDltValues.add(record.value()));
                return observedDltValues.contains(canaryPoison);
            });

            // The only message in DLT must be the canary, none of the 4 self-commands
            assertThat(observedDltValues).containsExactly(canaryPoison);
        }

        // The partition is not blocked: a legitimate order still reaches CONFIRMED
        Long orderId = createOrder("usr-student-after-self-commands");
        assertOrderReachesConfirmed(orderId);
    }

    @Test
    @DisplayName("broker outage: the outbox row stays unprocessed while Kafka is paused, then the relay delivers "
            + "it once the broker resumes — no data loss")
    void brokerOutage_shouldCauseNoDataLoss_relayResumesAfterUnpause() {
        String containerId = KAFKA.getContainerId();
        DockerClientFactory.instance().client().pauseContainerCmd(containerId).exec();
        try {
            Long orderId = createOrder("usr-student-broker-pause");

            // written synchronously in the same transaction as the state change, regardless of
            // broker availability (D1/KD4): the outage never loses the command itself
            List<OutboxEventEntity> holdRows = outboxEventRepository.findAll().stream()
                    .filter(row -> orderId.equals(row.getAggregateId())
                            && EVENT_TYPE_HOLD_CREATE_REQUESTED.equals(row.getEventType()))
                    .toList();
            assertThat(holdRows).hasSize(1);
            var outboxRowId = holdRows.get(0).getId();

            await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(8)).untilAsserted(() -> {
                OutboxEventEntity reloaded = outboxEventRepository.findById(outboxRowId).orElseThrow();
                assertThat(reloaded.isProcessed()).isFalse();
            });

            DockerClientFactory.instance().client().unpauseContainerCmd(containerId).exec();

            await().atMost(BROKER_OUTAGE_AWAIT_TIMEOUT).untilAsserted(() -> {
                OutboxEventEntity reloaded = outboxEventRepository.findById(outboxRowId).orElseThrow();
                assertThat(reloaded.isProcessed()).isTrue();
            });
            await().atMost(BROKER_OUTAGE_AWAIT_TIMEOUT).untilAsserted(() -> {
                OrderEntity reloadedOrder = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
                assertThat(reloadedOrder.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            });
        } finally {
            resumeIfPaused(containerId);
        }
    }

    private void resumeIfPaused(String containerId) {
        boolean paused = Boolean.TRUE.equals(DockerClientFactory.instance().client()
                .inspectContainerCmd(containerId).exec().getState().getPaused());
        if (paused) {
            DockerClientFactory.instance().client().unpauseContainerCmd(containerId).exec();
        }
    }

    @Test
    @DisplayName("createOrder: ITEM_CONFIRMED reaches market.events with the DEC-020 mechanics over the real "
            + "Kafka transport (US-7697 T01)")
    void createOrder_shouldPublishItemConfirmed_toMarketEvents() throws Exception {
        Long orderId = createOrder("usr-student-item-confirmed");
        String expectedOrderRef = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow().bankOrderId();

        List<String> observedItemConfirmed = new CopyOnWriteArrayList<>();
        try (KafkaConsumer<String, String> consumer =
                newRawConsumer("item-confirmed-capture-" + System.nanoTime())) {
            consumer.subscribe(List.of("market.events"));

            await().atMost(AWAIT_TIMEOUT).until(() -> {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(300));
                records.forEach(record -> {
                    if (record.value().contains("\"event_type\":\"ITEM_CONFIRMED\"")
                            && record.value().contains("\"order_id\":\"" + expectedOrderRef + "\"")) {
                        var organization = record.headers().lastHeader("organization_id");
                        assertThat(organization).isNotNull();
                        assertThat(new String(organization.value(), StandardCharsets.UTF_8))
                                .isEqualTo(TestOrganizations.ORG_A.toString());
                        observedItemConfirmed.add(record.value());
                    }
                });
                return !observedItemConfirmed.isEmpty();
            });
        }

        var envelope = new ObjectMapper().readTree(observedItemConfirmed.get(0));
        assertThat(envelope.get("organization_id").asText()).isEqualTo(TestOrganizations.ORG_A.toString());
        var payload = envelope.get("payload");
        assertThat(payload.get("max_charges").asInt()).isEqualTo(SHIELD_CHARGES);
        assertThat(payload.get("applicable_challenge_scope").asText()).isEqualTo("PRACTICAL_ONLY");
        assertOrderReachesConfirmed(orderId);
        assertThat(countOutboxRows(orderId, EVENT_TYPE_ITEM_PROVISION_REQUESTED)).isZero();
    }
}
