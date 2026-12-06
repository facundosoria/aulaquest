package com.utn.socialnotifications.chat.retention.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.model.ChatOutboxStatus;
import com.utn.socialnotifications.chat.outbox.ChatOutboxClaimer;
import com.utn.socialnotifications.chat.outbox.ChatOutboxRelay;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionEventProducer;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionStartedPayload;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.CourseRetentionProcessedEvent;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProvider;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.CourseRetentionProcessedEventRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Duration;
import java.time.Instant;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * Integration test suite for {@link RetentionStartService} with an embedded Kafka broker (HU 5/2 - T03).
 *
 * <p>Validates:
 * <ul>
 *   <li>Archiving a course with academic channels dispatches {@code chat.retention.started} to Kafka.</li>
 *   <li>Idempotency: replaying an event does not dispatch duplicate Kafka events.</li>
 *   <li>Clean execution for courses without channels (BR-03).</li>
 *   <li>Correct payload serialization and channel classification for both STUDENT_TEACHER and TEACHER_TEACHER.</li>
 * </ul>
 */
@ExtendWith(SpringExtension.class)
@EmbeddedKafka(partitions = 1, topics = {"chat.events"})
@DirtiesContext
@DisplayName("HU 5/2 / T03 — Retention Start Service EmbeddedKafka Integration Suite")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals", "PMD.ExcessiveImports", "PMD.TooManyMethods"})
class RetentionStartEmbeddedKafkaIntegrationTest {

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    private Consumer<String, String> consumer;
    private ChatRetentionEventProducer eventProducer;
    private ChatOutboxRelay relay;
    private List<ChatOutboxEvent> queued;
    private ObjectMapper objectMapper;

    private CourseRetentionProcessedEventRepository processedEvents;
    private ChatChannelRepository channelRepository;
    private ChatChannelMemberRepository memberRepository;
    private CourseMembershipProjectionRepository courseMembershipRepository;
    private ChannelRetentionRepository channelRetentionRepository;
    private ChatMessageRepository messageRepository;
    private RetentionPolicyProvider policyProvider;

    private RetentionStartServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

        final Map<String, Object> producerProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        producerProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        producerProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        final DefaultKafkaProducerFactory<String, String> pf = new DefaultKafkaProducerFactory<>(producerProps);
        final KafkaTemplate<String, String> template = new KafkaTemplate<>(pf);

        // The retention events go to the chat outbox; the real relay then publishes them to the embedded broker.
        final ChatOutboxEventRepository outboxRepository = mock(ChatOutboxEventRepository.class);
        queued = new ArrayList<>();
        when(outboxRepository.save(any(ChatOutboxEvent.class))).thenAnswer(invocation -> {
            final ChatOutboxEvent saved = invocation.getArgument(0);
            if (saved.getStatus() == ChatOutboxStatus.PENDING && !queued.contains(saved)) {
                queued.add(saved);
            }
            return saved;
        });
        final ChatOutboxClaimer claimer = mock(ChatOutboxClaimer.class);
        when(claimer.claimDue()).thenAnswer(invocation -> {
            final List<ChatOutboxEvent> due = new ArrayList<>(queued);
            queued.clear();
            return due;
        });
        relay = new ChatOutboxRelay(claimer, outboxRepository, template, 3, 1000L, 5000L);
        eventProducer = new ChatRetentionEventProducer(
                new ChatOutboxWriter(objectMapper, outboxRepository, "chat.events"));

        // Warm up broker metadata
        template.send("chat.events", "warmup", "{}").get(5, TimeUnit.SECONDS);

        final Map<String, Object> consumerProps = KafkaTestUtils.consumerProps(
                "test-retention-group", "true", embeddedKafkaBroker);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        final DefaultKafkaConsumerFactory<String, String> cf = new DefaultKafkaConsumerFactory<>(consumerProps);
        consumer = cf.createConsumer();
        embeddedKafkaBroker.consumeFromAnEmbeddedTopic(consumer, "chat.events");

        consumer.seekToEnd(consumer.assignment());
        for (final TopicPartition tp : consumer.assignment()) {
            consumer.position(tp);
        }

        processedEvents = mock(CourseRetentionProcessedEventRepository.class);
        channelRepository = mock(ChatChannelRepository.class);
        memberRepository = mock(ChatChannelMemberRepository.class);
        courseMembershipRepository = mock(CourseMembershipProjectionRepository.class);
        channelRetentionRepository = mock(ChannelRetentionRepository.class);
        messageRepository = mock(ChatMessageRepository.class);
        policyProvider = mock(RetentionPolicyProvider.class);

        when(policyProvider.retentionPeriod(Organizations.ORG_A)).thenReturn(Period.ofYears(5));

        service = new RetentionStartServiceImpl(
                processedEvents, channelRepository, memberRepository,
                courseMembershipRepository, channelRetentionRepository,
                messageRepository, policyProvider, new RetentionExpirationCalculator(), eventProducer
        );
    }

    @AfterEach
    void tearDown() {
        if (consumer != null) {
            consumer.close();
        }
    }

    @Test
    @DisplayName("Archiving course with both channel types publishes chat.retention.started events to Kafka")
    void archivingCourseWithBothChannelTypesPublishesToKafka() throws Exception {
        final UUID eventId = UUID.randomUUID();
        final UUID courseId = UUID.randomUUID();
        final UUID stChannelId = UUID.randomUUID();
        final UUID ttChannelId = UUID.randomUUID();
        final Instant archivedAt = Instant.parse("2026-10-15T12:00:00Z");

        final ChatChannel stChannel = createChannel(stChannelId, courseId,
                RoomKind.STUDENT_TEACHER, ArchiveEffect.RETAIN_UNDER_REGIME);
        final ChatChannel ttChannel = createChannel(ttChannelId, courseId,
                RoomKind.STAFF, ArchiveEffect.RETAIN_UNDER_REGIME);

        final UUID teacher1 = UUID.randomUUID();
        final UUID teacher2 = UUID.randomUUID();
        final ChatChannelMember m1 = createMember(ttChannelId, teacher1, ParticipantRole.PROFESSOR);
        final ChatChannelMember m2 = createMember(ttChannelId, teacher2, ParticipantRole.PROFESSOR);

        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(stChannel, ttChannel));
        when(channelRetentionRepository.existsById(any())).thenReturn(false);
        when(memberRepository.findByChannelIdAndLeftAtIsNull(ttChannelId)).thenReturn(List.of(m1, m2));

        service.startRetentionForCourse(eventId, courseId, archivedAt);

        // Verify database persistence
        verify(channelRetentionRepository, org.mockito.Mockito.times(2)).save(any(ChannelRetention.class));
        verify(messageRepository).markChannelMessagesRetained(stChannelId);
        verify(messageRepository).markChannelMessagesRetained(ttChannelId);
        verify(processedEvents).save(any(CourseRetentionProcessedEvent.class));

        // Read records from EmbeddedKafka
        final List<ConsumerRecord<String, String>> records = pollRecords(2, Duration.ofSeconds(10));
        assertThat(records).hasSize(2);

        // Assert contract for STUDENT_TEACHER
        final ConsumerRecord<String, String> stRecord = records.stream()
                .filter(r -> r.key().equals(stChannelId.toString()))
                .findFirst().orElseThrow();
        final JsonNode stJson = objectMapper.readTree(stRecord.value());
        assertThat(stJson.path("eventType").asText()).isEqualTo("CHAT_RETENTION_STARTED");
        assertThat(stJson.path("producer").asText()).isEqualTo("tema-11-chat");

        final JsonNode stPayload = stJson.path("payload");
        assertThat(stPayload.path("channel_id").asText()).isEqualTo(stChannelId.toString());
        assertThat(stPayload.path("course_id").asText()).isEqualTo(courseId.toString());
        assertThat(stPayload.path("channel_type").asText()).isEqualTo("STUDENT_TEACHER");
        assertThat(stPayload.path("retention_status").asText()).isEqualTo("VIGENTE");
        assertThat(stPayload.path("retention_period").asText()).isEqualTo("P5Y");
        assertThat(stPayload.path("course_archived_at").asText()).isEqualTo("2026-10-15T12:00:00Z");
        assertThat(stPayload.path("retention_started_at").asText()).isEqualTo("2026-10-15T12:00:00Z");
        assertThat(stPayload.path("retention_expires_at").asText()).isEqualTo("2031-10-15T12:00:00Z");
        assertThat(stPayload.get("decision_at").isNull()).isTrue();
        assertThat(stPayload.get("decision_by").isNull()).isTrue();

        // Assert contract for TEACHER_TEACHER
        final ConsumerRecord<String, String> ttRecord = records.stream()
                .filter(r -> r.key().equals(ttChannelId.toString()))
                .findFirst().orElseThrow();
        final JsonNode ttJson = objectMapper.readTree(ttRecord.value());
        assertThat(ttJson.path("payload").path("channel_type").asText()).isEqualTo("TEACHER_TEACHER");
    }

    @Test
    @DisplayName("Duplicate archive event is idempotent and does not publish to Kafka")
    void duplicateArchiveEventIsIdempotentAndDoesNotPublish() {
        final UUID eventId = UUID.randomUUID();
        final UUID courseId = UUID.randomUUID();
        final Instant archivedAt = Instant.now();

        when(processedEvents.existsById(eventId)).thenReturn(true);

        service.startRetentionForCourse(eventId, courseId, archivedAt);

        verify(channelRepository, never()).findByCourseId(any());
        final List<ConsumerRecord<String, String>> records = pollRecords(1, Duration.ofMillis(500));
        assertThat(records).isEmpty();
    }

    @Test
    @DisplayName("Course without channels terminates cleanly without error (BR-03)")
    void courseWithoutChannelsTerminatesCleanlyWithoutError() {
        final UUID eventId = UUID.randomUUID();
        final UUID courseId = UUID.randomUUID();

        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of());

        assertThatCode(() -> service.startRetentionForCourse(eventId, courseId, Instant.now()))
                .doesNotThrowAnyException();

        verify(processedEvents).save(any(CourseRetentionProcessedEvent.class));
        final List<ConsumerRecord<String, String>> records = pollRecords(1, Duration.ofMillis(500));
        assertThat(records).isEmpty();
    }

    @Test
    @DisplayName("Course with only social channels leaves social untouched (BR-01)")
    void courseWithOnlySocialChannelsLeavesSocialUntouched() {
        final UUID eventId = UUID.randomUUID();
        final UUID courseId = UUID.randomUUID();

        final ChatChannel groupChannel = createChannel(UUID.randomUUID(), courseId, RoomKind.GROUP,
                ArchiveEffect.UNTOUCHED);
        final ChatChannel pairChannel = createChannel(UUID.randomUUID(), courseId, RoomKind.STUDENT_PAIR,
                ArchiveEffect.UNTOUCHED);

        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(groupChannel, pairChannel));

        service.startRetentionForCourse(eventId, courseId, Instant.now());

        verify(channelRetentionRepository, never()).save(any());
        verify(messageRepository, never()).markChannelMessagesRetained(any());
        final List<ConsumerRecord<String, String>> records = pollRecords(1, Duration.ofMillis(500));
        assertThat(records).isEmpty();
    }

    private List<ConsumerRecord<String, String>> pollRecords(final int expectedCount, final Duration timeout) {
        relay.publishDue();
        final List<ConsumerRecord<String, String>> result = new ArrayList<>();
        final long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (result.size() < expectedCount && System.currentTimeMillis() < deadline) {
            final ConsumerRecords<String, String> polled = consumer.poll(Duration.ofMillis(200));
            for (final ConsumerRecord<String, String> rec : polled) {
                result.add(rec);
            }
        }
        return result;
    }

    private ChatChannel createChannel(final UUID id, final UUID targetCourseId,
                                      final RoomKind kind, final ArchiveEffect effect) {
        final DirectPlan plan = new DirectPlan(kind, targetCourseId, RoomAccess.OPEN, effect, false, false, true);
        return ChatChannel.fromPlan(id, "test-channel", plan, "key-" + id, Instant.now(), Organizations.ORG_A);
    }

    private ChatChannelMember createMember(final UUID channelId, final UUID userId, final ParticipantRole role) {
        final ChatChannelMember member = mock(ChatChannelMember.class);
        when(member.getChannelId()).thenReturn(channelId);
        when(member.getUserId()).thenReturn(userId);
        when(member.getMemberRole()).thenReturn(role);
        return member;
    }
}
