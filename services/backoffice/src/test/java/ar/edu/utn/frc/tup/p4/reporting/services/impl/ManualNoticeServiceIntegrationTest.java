package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeResultDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.NoticeDispatch;
import ar.edu.utn.frc.tup.p4.reporting.repositories.NoticeDispatchRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualNoticeService;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * Cross-testing of Mateo's S3-31 (HU24) against a real PostgreSQL: the
 * idempotency of the manual notice rests on the native INSERT ... ON
 * CONFLICT of V38, which the unit tests mock, and on the outbox row being
 * written in the same transaction as the notice.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@DisplayName("S3-31 manual notice on PostgreSQL (cross-testing Mateo)")
class ManualNoticeServiceIntegrationTest {

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private static final String EVENT_TYPE = "MANUAL_STUDENT_NOTICE_REQUESTED";

    private static final String AGGREGATE_TYPE = "NoticeDispatch";

    private static final String COHORT = "6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b";

    private static final String TEACHER = "prof-it";

    private static final UUID ORGANIZATION = UUID.fromString("5a1e0c2d-7b3f-4c8e-9d41-0f6a2b7c8d90");

    private static final UUID OTHER_ORGANIZATION = UUID.fromString("b7d3e9f1-2a4c-4b6d-8e0f-1c3a5e7f9b2d");

    private static final int CALLERS = 2;

    private static final long WAIT_SECONDS = 30L;

    /** Real outbox, so a test can make its append fail and check the rollback. */
    @MockitoSpyBean
    private DomainEventOutbox domainEventOutbox;

    private final ManualNoticeService manualNoticeService;

    private final NoticeDispatchRepository noticeDispatchRepository;

    private final OutboxMessageRepository outboxMessageRepository;

    private final ObjectMapper objectMapper;

    ManualNoticeServiceIntegrationTest(ManualNoticeService manualNoticeService,
                                       NoticeDispatchRepository noticeDispatchRepository,
                                       OutboxMessageRepository outboxMessageRepository,
                                       ObjectMapper objectMapper) {
        this.manualNoticeService = manualNoticeService;
        this.noticeDispatchRepository = noticeDispatchRepository;
        this.outboxMessageRepository = outboxMessageRepository;
        this.objectMapper = objectMapper;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
    }

    private static ManualNoticeRequestDto request(UUID studentId) {
        return ManualNoticeRequestDto.builder()
                .courseId(COHORT)
                .studentId(studentId)
                .reason("Te recordamos que tenés evaluaciones pendientes.")
                .build();
    }

    private List<OutboxMessage> noticeEventsOf(UUID noticeId) {
        return outboxMessageRepository.findAll().stream()
                .filter(message -> EVENT_TYPE.equals(message.getEventType()))
                .filter(message -> noticeId.toString().equals(message.getAggregateId()))
                .toList();
    }

    private List<OutboxMessage> noticeEventsOfStudent(UUID studentId) {
        return outboxMessageRepository.findAll().stream()
                .filter(message -> EVENT_TYPE.equals(message.getEventType()))
                .filter(message -> studentId.toString().equals(message.getParamKey()))
                .toList();
    }

    @Test
    @DisplayName("A new key stores one notice and writes its T11 event to the outbox, in snake_case")
    void notify_newKey_storesNoticeAndWritesItsEvent() throws JsonProcessingException {
        // GIVEN
        UUID studentId = UUID.randomUUID();
        String key = "it-new-" + UUID.randomUUID();

        // WHEN
        ManualNoticeResultDto result = manualNoticeService.notify(request(studentId), key, TEACHER, ORGANIZATION);

        // THEN
        NoticeDispatch stored = noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(ORGANIZATION, key).orElseThrow();
        assertThat(result.isReplayed()).isFalse();
        assertThat(stored.getId()).isEqualTo(result.getNoticeId());
        assertThat(stored.getRequestedBy()).isEqualTo(TEACHER);
        List<OutboxMessage> events = noticeEventsOf(result.getNoticeId());
        assertThat(events).hasSize(1);
        OutboxMessage event = events.get(0);
        assertThat(event.getTopic()).isEqualTo("notifications.events");
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getAggregateType()).isEqualTo(AGGREGATE_TYPE);
        // Key of the T11 contract (C3-05): the student, so its notices keep their order.
        assertThat(event.getParamKey()).isEqualTo(studentId.toString());
        JsonNode envelope = objectMapper.readTree(event.getPayload());
        assertThat(envelope.get("event_type").asText()).isEqualTo(EVENT_TYPE);
        JsonNode payload = envelope.get("payload");
        assertThat(payload.get("notice_id").asText()).isEqualTo(result.getNoticeId().toString());
        assertThat(payload.get("student_id").asText()).isEqualTo(studentId.toString());
        assertThat(payload.get("course_cohort_id").asText()).isEqualTo(COHORT);
        assertThat(payload.get("course_id").asText()).isEqualTo(COHORT);
        assertThat(payload.get("reason").asText()).isEqualTo(request(studentId).getReason());
        assertThat(payload.get("source").asText()).isEqualTo("backoffice-service");
        assertThat(payload.get("sent_by").asText()).isEqualTo(TEACHER);
        assertThat(payload.has("sentBy")).isFalse();
    }

    @Test
    @DisplayName("When the outbox fails, the notice is rolled back with it and nothing is stored")
    void notify_outboxFails_rollsTheNoticeBack() {
        // GIVEN
        UUID studentId = UUID.randomUUID();
        String key = "it-rollback-" + UUID.randomUUID();
        // Stub the spy itself: the injected bean is the transactional proxy around it (MANDATORY).
        DomainEventOutbox spy = AopTestUtils.getUltimateTargetObject(domainEventOutbox);
        doThrow(new IllegalStateException("outbox unavailable")).when(spy).append(any());

        // WHEN
        assertThatThrownBy(() -> manualNoticeService.notify(request(studentId), key, TEACHER, ORGANIZATION))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("outbox unavailable");

        // THEN: the native insert already ran, so only the rollback can remove it
        assertThat(noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(ORGANIZATION, key)).isEmpty();
        assertThat(noticeEventsOfStudent(studentId)).isEmpty();
    }

    @Test
    @DisplayName("A retry with the same key answers the same notice and writes no second event")
    void notify_sameKeyTwice_replaysWithoutSecondEvent() {
        // GIVEN
        UUID studentId = UUID.randomUUID();
        String key = "it-retry-" + UUID.randomUUID();
        ManualNoticeResultDto first = manualNoticeService.notify(request(studentId), key, TEACHER, ORGANIZATION);

        // WHEN
        ManualNoticeResultDto retry = manualNoticeService.notify(request(studentId), "  " + key + "  ", TEACHER, ORGANIZATION);

        // THEN
        assertThat(retry.isReplayed()).isTrue();
        assertThat(retry.getNoticeId()).isEqualTo(first.getNoticeId());
        assertThat(noticeEventsOf(first.getNoticeId())).hasSize(1);
    }

    @Test
    @DisplayName("Two simultaneous requests with the same key store one notice and one event (CA3)")
    void notify_sameKeyAtOnce_storesOneNoticeAndOneEvent() throws Exception {
        // GIVEN: both callers wait at the same gate and then call at once
        UUID studentId = UUID.randomUUID();
        String key = "it-race-" + UUID.randomUUID();
        CountDownLatch gate = new CountDownLatch(1);
        Callable<ManualNoticeResultDto> call = () -> {
            gate.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return manualNoticeService.notify(request(studentId), key, TEACHER, ORGANIZATION);
        };
        ExecutorService pool = Executors.newFixedThreadPool(CALLERS);
        List<ManualNoticeResultDto> results;
        try {
            List<Future<ManualNoticeResultDto>> futures = List.of(pool.submit(call), pool.submit(call));
            gate.countDown();

            // WHEN
            results = List.of(
                    futures.get(0).get(WAIT_SECONDS, TimeUnit.SECONDS),
                    futures.get(1).get(WAIT_SECONDS, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        // THEN
        assertThat(results).extracting(ManualNoticeResultDto::getNoticeId).containsOnly(results.get(0).getNoticeId());
        assertThat(results).extracting(ManualNoticeResultDto::isReplayed).containsExactlyInAnyOrder(false, true);
        assertThat(noticeDispatchRepository.findAll())
                .filteredOn(notice -> key.equals(notice.getIdempotencyKey()))
                .hasSize(1);
        assertThat(noticeEventsOf(results.get(0).getNoticeId())).hasSize(1);
    }

    @Test
    @DisplayName("A reason and a key at their limits fit the V38 columns and are stored whole")
    void notify_reasonAndKeyAtTheirLimits_storesThemWhole() {
        // GIVEN: 450 characters of reason and 200 of key, the longest the service accepts
        String prefix = "it-limit-" + UUID.randomUUID() + "-";
        String key = prefix + "k".repeat(NoticeDispatch.IDEMPOTENCY_KEY_MAX_LENGTH - prefix.length());
        ManualNoticeRequestDto atLimit = request(UUID.randomUUID());
        atLimit.setReason("ñ".repeat(NoticeDispatch.REASON_MAX_LENGTH));

        // WHEN
        ManualNoticeResultDto result = manualNoticeService.notify(atLimit, key, TEACHER, ORGANIZATION);

        // THEN
        NoticeDispatch stored = noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(ORGANIZATION, key).orElseThrow();
        assertThat(stored.getId()).isEqualTo(result.getNoticeId());
        assertThat(stored.getIdempotencyKey()).hasSize(NoticeDispatch.IDEMPOTENCY_KEY_MAX_LENGTH);
        assertThat(stored.getReason()).isEqualTo(atLimit.getReason());
    }

    @Test
    @DisplayName("The same key in two organizations stores two notices and never replays across them")
    void notify_sameKeyInAnotherOrganization_storesItsOwnNotice() {
        // GIVEN
        UUID studentId = UUID.randomUUID();
        String key = "it-tenants-" + UUID.randomUUID();
        ManualNoticeResultDto first = manualNoticeService.notify(request(studentId), key, TEACHER, ORGANIZATION);

        // WHEN
        ManualNoticeResultDto other =
                manualNoticeService.notify(request(studentId), key, TEACHER, OTHER_ORGANIZATION);

        // THEN
        assertThat(other.isReplayed()).isFalse();
        assertThat(other.getNoticeId()).isNotEqualTo(first.getNoticeId());
        assertThat(noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(OTHER_ORGANIZATION, key))
                .get().extracting(NoticeDispatch::getId).isEqualTo(other.getNoticeId());
        assertThat(noticeEventsOf(first.getNoticeId())).extracting(OutboxMessage::getOrganizationId)
                .containsExactly(ORGANIZATION);
        assertThat(noticeEventsOf(other.getNoticeId())).extracting(OutboxMessage::getOrganizationId)
                .containsExactly(OTHER_ORGANIZATION);
    }
}
