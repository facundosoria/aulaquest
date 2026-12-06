import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventEnvelopes;
import ar.edu.utn.frc.tup.p4.attempts.integration.GradeRectificationFact;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.events.AttemptFinalizedPayload;
import ar.edu.utn.frc.tup.p4.events.ChallengeCorrectedPayload;
import ar.edu.utn.frc.tup.p4.events.GradeRectifiedPayload;
import ar.edu.utn.frc.tup.p4.events.OutboxEventPublisher;
import ar.edu.utn.frc.tup.p4.events.OutboxEventWriter;
import ar.edu.utn.frc.tup.p4.events.PlatformEventProperties;
import ar.edu.utn.frc.tup.p4.events.TheoreticalContentPersistedPayload;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.springframework.data.domain.Pageable;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class EngineInteropProbe {
  private static final String TOPIC = "challenges.events";
  private static final UUID CHALLENGE = UUID.fromString("66666666-6666-6666-6666-666666666666");
  private static final UUID ATTEMPT = UUID.fromString("22222222-2222-2222-2222-222222222222");
  private static final Instant AT = Instant.parse("2026-09-27T15:30:00Z");
  private static final UUID AUDIT = UUID.fromString("33333333-3333-3333-3333-333333333333");
  private static final String REASON = "😀".repeat(2000);
  public static void main(String[] args) throws Exception {
    var mapper = JsonMapper.builder().findAndAddModules()
        .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS).build();
    var kafka = new EmbeddedKafkaKraftBroker(1, 1, TOPIC);
    kafka.afterPropertiesSet();
    DefaultKafkaProducerFactory<String, String> factory = null;
    try {
      var rows = new LinkedHashMap<UUID, OutboxEventEntity>();
      var repository = mock(OutboxEventRepository.class);
      when(repository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> {
        OutboxEventEntity row = invocation.getArgument(0);
        rows.put(row.getOutboxId(), row);
        return row;
      });
      when(repository.findReadyToPublish(anyString(), any(Instant.class), any(Pageable.class)))
          .thenAnswer(invocation -> {
            String status = invocation.getArgument(0);
            Instant now = invocation.getArgument(1);
            Pageable page = invocation.getArgument(2);
            return rows.values().stream().filter(row -> status.equals(row.getStatus()) && !row.isDeleted()
                    && !row.getNextAttemptAt().isAfter(now))
                .sorted(Comparator.comparing(OutboxEventEntity::getCreatedAt)
                    .thenComparing(row -> row.getOutboxId().toString()))
                .limit(page.getPageSize()).toList();
          });
      var properties = new PlatformEventProperties();
      var writer = new OutboxEventWriter(repository, mapper, properties);
      writer.write(new OutboxEventWriter.PendingEvent("THEORETICAL_CONTENT_PERSISTED", "CONTENT",
          CHALLENGE.toString(), CHALLENGE.toString(),
          new TheoreticalContentPersistedPayload(CHALLENGE.toString(), UUID.randomUUID().toString()), AT));
      writer.write(new OutboxEventWriter.PendingEvent("ATTEMPT_FINALIZED", "EVALUATION", "evaluation",
          ATTEMPT.toString(), new AttemptFinalizedPayload(ATTEMPT.toString(), AT), AT.minusNanos(1000)));
      writer.write(new OutboxEventWriter.PendingEvent("CHALLENGE_CORRECTED", "EVALUATION", "evaluation",
          ATTEMPT.toString(), new ChallengeCorrectedPayload(ATTEMPT.toString(),
              new BigDecimal("87.50"), "COMPLETED"), AT));
      writer.write(new OutboxEventWriter.PendingEvent("CHALLENGE_GRADE_RECTIFIED", "EVALUATION", "evaluation",
          ATTEMPT.toString(), new GradeRectifiedPayload(ATTEMPT.toString(), 2, new BigDecimal("87.50"),
              new BigDecimal("90.00"), AUDIT.toString(), REASON, "professor-1", AT.plusSeconds(1)), AT.plusSeconds(1)));

      var content = mock(ContentConfirmation.class);
      var transitions = mock(AttemptFactTransitions.class);
      var rectifications = mock(AttemptGradeRectification.class);
      when(rectifications.apply(any(UUID.class), any(GradeRectificationFact.class), eq(ChallengeType.THEORETICAL)))
          .thenReturn(AttemptGradeRectification.APPLIED);
      var envelopes = new ChallengeEventEnvelopes(mapper,
          Arrays.asList(ChallengeEventEnvelopes.DEFAULT_PRACTICAL.split(",")),
          Arrays.asList(ChallengeEventEnvelopes.DEFAULT_THEORETICAL.split(",")));
      var listener = new ChallengeEventListener(envelopes, content, mock(ChallengeLifecycle.class), transitions,
          mock(PracticalAttemptFactReader.class), mock(TheoreticalAttemptFactReader.class), new SimpleMeterRegistry());
      listener.setRectifications(rectifications);
      var producerProperties = new HashMap<String, Object>();
      producerProperties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBrokersAsString());
      producerProperties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
      producerProperties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
      producerProperties.put(ProducerConfig.ACKS_CONFIG, "all");
      producerProperties.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
      factory = new DefaultKafkaProducerFactory<>(producerProperties);
      var template = new KafkaTemplate<>(factory);
      var publisher = new OutboxEventPublisher(repository, template, properties, Clock.systemUTC(),
          new SimpleMeterRegistry());

      var consumerProperties = new HashMap<String, Object>();
      consumerProperties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBrokersAsString());
      consumerProperties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
      consumerProperties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
      consumerProperties.put(ConsumerConfig.GROUP_ID_CONFIG, "interop-" + UUID.randomUUID());
      consumerProperties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
      try (var consumer = new KafkaConsumer<String, String>(consumerProperties)) {
        consumer.subscribe(List.of(TOPIC));
        consumer.poll(Duration.ofMillis(200));
        publisher.publishPending();
        var records = new ArrayList<ConsumerRecord<String, String>>();
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (records.size() < 4 && System.nanoTime() < deadline) {
          consumer.poll(Duration.ofMillis(200)).forEach(records::add);
        }
        if (records.size() != 4) throw new AssertionError("Se esperaban 4 mensajes Kafka, llegaron " + records.size());
        var attemptEventTypes = new ArrayList<String>();
        for (var record : records) {
          listener.onMessage(record.value());
          if (record.key().equals(ATTEMPT.toString())) {
            attemptEventTypes.add(mapper.readTree(record.value()).path("event_type").asText());
          }
          if (!record.topic().equals(TOPIC)) throw new AssertionError("Wrong topic " + record.topic());
          if (!record.key().equals(CHALLENGE.toString()) && !record.key().equals(ATTEMPT.toString())) {
            throw new AssertionError("Unexpected Kafka key " + record.key());
          }
        }
        if (!attemptEventTypes.equals(List.of("ATTEMPT_FINALIZED", "CHALLENGE_CORRECTED", "CHALLENGE_GRADE_RECTIFIED"))) {
          throw new AssertionError("Orden inesperado para el intento: " + attemptEventTypes);
        }
        var pendingRows = new ArrayList<>(rows.values());
        var contentRow = pendingRows.get(0);
        var finalizedRow = pendingRows.get(1);
        var correctedRow = pendingRows.get(2);
        var rectifiedRow = pendingRows.get(3);
        verify(content).record(contentRow.getEventId(), CHALLENGE, ChallengeType.THEORETICAL);
        verify(transitions).applyFinalization(finalizedRow.getEventId(), ATTEMPT, AT, ChallengeType.THEORETICAL);
        verify(transitions).correctAttempt(eq(correctedRow.getEventId()), eq(ATTEMPT),
            argThat(fact -> fact.status().equals("COMPLETED")
                && fact.quality().compareTo(new BigDecimal("87.50")) == 0), eq(ChallengeType.THEORETICAL));
        verify(rectifications).apply(eq(rectifiedRow.getEventId()), argThat(fact -> fact.attemptId().equals(ATTEMPT)
            && fact.gradeRevision() == 2 && fact.previousQuality().compareTo(new BigDecimal("87.50")) == 0
            && fact.quality().compareTo(new BigDecimal("90.00")) == 0 && fact.auditId().equals(AUDIT.toString())
            && fact.reason().equals(REASON) && fact.performedByUserId().equals("professor-1")
            && fact.rectifiedAt().equals(AT.plusSeconds(1))), eq(ChallengeType.THEORETICAL));
        if (pendingRows.stream().anyMatch(row -> !OutboxEventEntity.STATUS_PUBLISHED.equals(row.getStatus()))) {
          throw new AssertionError("Quedo un evento sin publicar");
        }
      }
      System.out.println("PASS: G04 OutboxEventPublisher -> embedded Kafka String wire -> Motor ChallengeEventListener; 4 events, rectification v1, reason=2000, attempt order verified");
    } finally {
      if (factory != null) factory.destroy();
      kafka.destroy();
    }
  }
}
