package ar.edu.utn.frc.tup.p4.llm.motor;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusProperties;
import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScoreUpdate;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.client.RestClient;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MotorDeliveryTest {
    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();
    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final UUID ORGANIZATION = UUID.randomUUID();
    private static final UUID COHORT = UUID.randomUUID();
    private static final UUID STUDENT = UUID.randomUUID();
    private final ObjectMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();
    private MotorDeliveryRepository repository;
    private AttemptJpaRepository attempts;
    private MotorDeliveryStore store;
    private MotorAiProperties properties;
    private ServiceTokenClient tokens;
    private MotorDeliveryDispatcher dispatcher;
    private ObjectProvider<KafkaTemplate<String, String>> kafka;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        repository = mock(MotorDeliveryRepository.class);
        attempts = mock(AttemptJpaRepository.class);
        properties = new MotorAiProperties();
        properties.setEnabled(true);
        store = new MotorDeliveryStore(repository, properties, mapper, new KafkaCorrelationContext(),
                attempts, new PlatformEventBusProperties());
        tokens = mock(ServiceTokenClient.class);
        when(tokens.token(anyString(), anyString(), any(UUID.class))).thenReturn("synthetic-token");
        kafka = mock(ObjectProvider.class);
        dispatcher = new MotorDeliveryDispatcher(repository, store,
                RestClient.builder().baseUrl(wireMock.baseUrl()).build(), tokens, properties, kafka,
                new PlatformEventBusProperties());
    }

    @Test
    void announcementUsesItsOwnStableIdentityAndNoGradeOrRubric() throws Exception {
        store.announce(attempt());
        var capture = ArgumentCaptor.forClass(MotorDeliveryEntity.class);
        verify(repository).save(capture.capture());
        var row = capture.getValue();
        var body = mapper.readTree(row.getBody());
        assertThat(body.path("source_event_id").asText()).isEqualTo(row.getId().toString());
        assertThat(body.path("source_event_type").asText()).isEqualTo("SCORE_DEFERRED");
        assertThat(body.has("score_uso_ia")).isFalse();
        assertThat(body.has("rubric_version_id")).isFalse();
        assertThat(body.path("occurred_at").asText()).isEqualTo("2026-10-13T12:00:00Z");
        assertThat(body.has("sourceEventId")).isFalse();
    }

    @Test
    void anUnderReviewResultOnlyAnnouncesAndNeverQueuesAResultForMotor() throws Exception {
        when(attempts.findByIdForUpdate(ATTEMPT.toString())).thenReturn(Optional.of(attempt()));
        UUID id = UUID.randomUUID();
        String detail = "{\"review_due_at\":\"2026-10-14T08:00:00Z\"}";

        store.forward(new LlmScoreUpdate(id, "SCORE_UNDER_REVIEW", ATTEMPT, COHORT, STUDENT, null, detail,
                Instant.parse("2026-10-13T12:30:00Z"), null));

        var capture = ArgumentCaptor.forClass(MotorDeliveryEntity.class);
        verify(repository, times(1)).save(capture.capture());
        var row = capture.getValue();
        assertThat(row.getKind()).isEqualTo("ANNOUNCEMENT");
        assertThat(mapper.readTree(row.getBody()).path("source_event_type").asText()).isEqualTo("SCORE_DEFERRED");
        assertThat(mapper.readTree(row.getBody()).has("score_uso_ia")).isFalse();
    }

    @Test
    void anUnderReviewResultKeepsTheExistingAnnouncementAndAddsNothing() {
        when(attempts.findByIdForUpdate(ATTEMPT.toString())).thenReturn(Optional.of(attempt()));
        when(repository.findByAttemptIdAndIdentityKey(ATTEMPT.toString(), "ANNOUNCEMENT"))
                .thenReturn(Optional.of(row("ANNOUNCEMENT")));

        store.forward(new LlmScoreUpdate(UUID.randomUUID(), "SCORE_UNDER_REVIEW", ATTEMPT, COHORT, STUDENT, null,
                "{\"review_due_at\":\"2026-10-14T08:00:00Z\"}", Instant.now(), null));

        verify(repository, never()).save(any());
    }

    @Test
    void anUnderReviewResultDoesNothingWhenMotorIntegrationIsDisabled() {
        properties.setEnabled(false);

        store.forward(new LlmScoreUpdate(UUID.randomUUID(), "SCORE_UNDER_REVIEW", ATTEMPT, COHORT, STUDENT, null,
                "{\"review_due_at\":\"2026-10-14T08:00:00Z\"}", Instant.now(), null));

        verifyNoInteractions(attempts, repository);
    }

    @Test
    void aDisabledAttemptDoesNotAnnounceItsEvaluation() {
        store.announce(disabledAttempt());

        verify(repository, never()).save(any());
    }

    @Test
    void aDisabledTechnicalCorrectionIsStoredWithoutAnAnnouncement() {
        when(attempts.findByIdForUpdate(ATTEMPT.toString())).thenReturn(Optional.of(disabledAttempt()));

        assertThat(store.correction(new ChallengeCorrectedPayload(ATTEMPT.toString(), BigDecimal.TEN, "COMPLETED")))
                .isTrue();

        var capture = ArgumentCaptor.forClass(MotorDeliveryEntity.class);
        verify(repository).save(capture.capture());
        assertThat(capture.getValue().getKind()).isEqualTo("CORRECTION");
        assertThat(capture.getValue().getBody()).contains("\"organization_id\":\"" + ORGANIZATION + "\"");
        verify(repository, never()).findByAttemptIdAndIdentityKey(anyString(), eq("ANNOUNCEMENT"));
    }

    @Test
    void aDisabledCorrectionDispatchesWithoutWaitingForAnAnnouncement() {
        var row = row("CORRECTION");
        batch(row);
        when(repository.findByAttemptIdAndIdentityKey(anyString(), eq("ANNOUNCEMENT"))).thenReturn(Optional.empty());
        when(repository.findLlmDisabledAttempt(ATTEMPT.toString())).thenReturn(Optional.of(ATTEMPT.toString()));
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(kafka.getIfAvailable()).thenReturn(template);
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch();

        assertThat(row.getStatus()).isEqualTo("DELIVERED");
        verify(template).send(any(ProducerRecord.class));
    }

    @Test
    void repeatedAnnouncementDoesNotGenerateAnotherReceipt() {
        when(repository.findByAttemptIdAndIdentityKey(ATTEMPT.toString(), "ANNOUNCEMENT"))
                .thenReturn(Optional.of(row("ANNOUNCEMENT")));
        store.announce(attempt());
        verify(repository, never()).save(any());
    }

    @Test
    void anExistingAnnouncementFromAnotherOrganizationFailsClosed() {
        var foreign = MotorDeliveryEntity.builder().organizationId(UUID.randomUUID()).build();
        when(repository.findByAttemptIdAndIdentityKey(ATTEMPT.toString(), "ANNOUNCEMENT"))
                .thenReturn(Optional.of(foreign));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.announce(attempt()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("different organization");
        verify(repository, never()).save(any());
    }

    @Test
    void resultProjectionExcludesChatDimensionsAndPrivateReference() throws Exception {
        UUID id = UUID.randomUUID();
        String detail = "{\"rubric_version_id\":\"" + UUID.randomUUID()
                + "\",\"transcript\":\"private\",\"expected_solution\":\"private\",\"dimensions\":[]}";
        var request = MotorAiRequest.result(new LlmScoreUpdate(id, "SCORE_CALCULATED", ATTEMPT,
                COHORT, STUDENT, 76, detail, Instant.now(), null), mapper.readTree(detail));
        var body = mapper.readTree(mapper.writeValueAsString(request));
        assertThat(body.path("source_event_id").asText()).isEqualTo(id.toString());
        assertThat(body.path("score_uso_ia").asInt()).isEqualTo(76);
        assertThat(body.has("transcript")).isFalse();
        assertThat(body.has("expected_solution")).isFalse();
        assertThat(body.has("dimensions")).isFalse();
    }

    @Test
    void correctionWaitsForConfirmedAnnouncementWithoutTouchingTheNetwork() {
        var row = row("CORRECTION");
        when(repository.findReady(any(), any())).thenReturn(List.of(row));
        when(repository.findLlmDisabledAttempt(ATTEMPT.toString())).thenReturn(Optional.empty());
        when(repository.findByAttemptIdAndIdentityKey(anyString(), eq("ANNOUNCEMENT")))
                .thenReturn(Optional.of(row("ANNOUNCEMENT")));
        dispatcher.dispatch();
        verifyNoInteractions(tokens);
        verify(repository, never()).findByIdForUpdate(any());
        wireMock.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void successfulAcknowledgementMarksTheOriginalRowDelivered() throws Exception {
        var row = row("ANNOUNCEMENT");
        batch(row);
        wireMock.stubFor(post(anyUrl()).willReturn(aResponse().withStatus(200)));
        dispatcher.dispatch();
        assertThat(row.getStatus()).isEqualTo("DELIVERED");
        wireMock.verify(postRequestedFor(urlPathEqualTo(path()))
                .withQueryParam("organization_id", equalTo(ORGANIZATION.toString()))
                .withHeader("Authorization", equalTo("Bearer synthetic-token"))
                .withRequestBody(equalToJson(row.getBody())).withHeader("X-Request-Id", equalTo("request-test")));
        verify(tokens).token("engine-challenge-service", "practical-challenge.ai-evaluation.write", ORGANIZATION);
    }

    @Test
    void restartAndRedeliveryPreserveIdentityAndBody() {
        var row = row("ANNOUNCEMENT");
        String original = row.getBody();
        batch(row);
        wireMock.stubFor(post(anyUrl()).willReturn(aResponse().withStatus(503)));
        dispatcher.dispatch();
        assertThat(row.getStatus()).isEqualTo("PENDING");
        wireMock.stubFor(post(anyUrl()).willReturn(aResponse().withStatus(200)));
        dispatcher.dispatch();
        assertThat(row.getBody()).isEqualTo(original);
        assertThat(row.getStatus()).isEqualTo("DELIVERED");
        wireMock.verify(2, postRequestedFor(anyUrl()).withRequestBody(equalToJson(original)));
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 403, 404, 409})
    void permanentRejectionNeedsReconciliationAndNeverStoresProviderBody(int status) {
        var row = row("ANNOUNCEMENT");
        batch(row);
        wireMock.stubFor(post(anyUrl()).willReturn(aResponse().withStatus(status).withBody("PRIVATE_CANARY")));
        dispatcher.dispatch();
        assertThat(row.getStatus()).isEqualTo("BLOCKED");
        assertThat(row.getLastError()).isEqualTo("HTTP_" + status).doesNotContain("PRIVATE_CANARY");
    }

    @Test
    void rateLimitKeepsNotificationAndHonorsRetryAfter() {
        var row = row("ANNOUNCEMENT");
        batch(row);
        wireMock.stubFor(post(anyUrl()).willReturn(aResponse().withStatus(429).withHeader("Retry-After", "120")));
        Instant before = Instant.now();
        dispatcher.dispatch();
        assertThat(row.getStatus()).isEqualTo("PENDING");
        assertThat(row.getNextAttemptAt()).isAfterOrEqualTo(before.plusSeconds(120));
    }

    @Test
    void disabledRolloutDoesNotStoreOrReplaceCorrection() {
        properties.setEnabled(false);
        store.announce(attempt());
        assertThat(store.correction(new ChallengeCorrectedPayload(ATTEMPT.toString(), BigDecimal.TEN, "COMPLETED")))
                .isFalse();
        verify(repository, never()).save(any());
    }

    @Test
    void unauthorizedRefreshesTheDestinationTokenAndReusesTheBody() {
        var row = row("ANNOUNCEMENT");
        batch(row);
        wireMock.stubFor(post(anyUrl()).inScenario("refresh").whenScenarioStateIs("Started")
                .willSetStateTo("authorized").willReturn(aResponse().withStatus(401)));
        wireMock.stubFor(post(anyUrl()).inScenario("refresh").whenScenarioStateIs("authorized")
                .willReturn(aResponse().withStatus(200)));
        dispatcher.dispatch();
        verify(tokens).invalidate("engine-challenge-service", "practical-challenge.ai-evaluation.write", ORGANIZATION);
        wireMock.verify(2, postRequestedFor(anyUrl()).withRequestBody(equalToJson(row.getBody())));
        assertThat(row.getStatus()).isEqualTo("DELIVERED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void acknowledgedAnnouncementAllowsKafkaCorrectionAndWaitsForBrokerAck() throws Exception {
        var row = row("CORRECTION");
        batch(row);
        var announcement = row("ANNOUNCEMENT");
        announcement.delivered();
        when(repository.findByAttemptIdAndIdentityKey(anyString(), eq("ANNOUNCEMENT")))
                .thenReturn(Optional.of(announcement));
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(kafka.getIfAvailable()).thenReturn(template);
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        dispatcher.dispatch();
        assertThat(row.getStatus()).isEqualTo("DELIVERED");
        var capture = org.mockito.ArgumentCaptor.forClass(org.apache.kafka.clients.producer.ProducerRecord.class);
        verify(template).send(capture.capture());
        assertThat(capture.getValue().key()).isEqualTo(ATTEMPT.toString());
        assertThat(capture.getValue().topic()).isEqualTo("challenges.events");
        assertThat(capture.getValue().value()).isInstanceOf(String.class);
        var sent = mapper.readTree((String) capture.getValue().value());
        assertThat(sent.path("organization_id").asText()).isEqualTo(ORGANIZATION.toString());
        assertThat(sent.path("event_id").asText()).isEqualTo(row.getId().toString());
        assertThat(sent.path("payload")).isEqualTo(mapper.readTree(row.getBody()).path("payload"));
        assertThat(capture.getValue().headers().lastHeader("organization_id").value())
                .isEqualTo(ORGANIZATION.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try (var serializer = new org.apache.kafka.common.serialization.StringSerializer()) {
            assertThat(serializer.serialize(capture.getValue().topic(), (String) capture.getValue().value()))
                    .isEqualTo(((String) capture.getValue().value()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        assertThat(mapper.readTree(row.getBody()).has("organization_id")).isFalse();
        verifyNoInteractions(tokens);
    }

    @Test
    void missingKafkaProducerRetainsTheTechnicalNotification() {
        var row = row("CORRECTION");
        batch(row);
        var announcement = row("ANNOUNCEMENT");
        announcement.delivered();
        when(repository.findByAttemptIdAndIdentityKey(anyString(), eq("ANNOUNCEMENT")))
                .thenReturn(Optional.of(announcement));
        dispatcher.dispatch();
        assertThat(row.getStatus()).isEqualTo("PENDING");
        assertThat(row.getLastError()).isEqualTo("TRANSPORT_FAILURE");
    }

    @Test
    void frozenTechnicalQualityDoesNotRoundThroughADouble() throws Exception {
        String body = ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventWire.withOrganization(
                "{\"quality\":69.999999999999999999}", ORGANIZATION);
        assertThat(body).contains("\"quality\":69.999999999999999999");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aConflictingCorrectionEnvelopeIsRetainedWithoutPublishing() {
        var row = row("CORRECTION");
        org.springframework.test.util.ReflectionTestUtils.setField(row, "body",
                "{\"organization_id\":\"" + UUID.randomUUID() + "\"}");
        batch(row);
        when(repository.findLlmDisabledAttempt(ATTEMPT.toString())).thenReturn(Optional.of(ATTEMPT.toString()));
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(kafka.getIfAvailable()).thenReturn(template);

        dispatcher.dispatch();

        verify(template, never()).send(any(ProducerRecord.class));
        assertThat(row.getStatus()).isEqualTo("PENDING");
        assertThat(row.getLastError()).isEqualTo("TRANSPORT_FAILURE");
    }

    private void batch(MotorDeliveryEntity row) {
        when(repository.findReady(any(), any())).thenReturn(List.of(row));
        when(repository.findByIdForUpdate(row.getId())).thenReturn(Optional.of(row));
    }

    private AttemptEntity attempt() {
        return AttemptEntity.builder().id(ATTEMPT.toString()).organizationId(ORGANIZATION)
                .practicalChallenge(challenge()).studentId(STUDENT.toString())
                .courseCohortId(COHORT.toString()).submissionDatetime(Instant.parse("2026-10-13T12:00:00Z")).build();
    }

    private AttemptEntity disabledAttempt() {
        return AttemptEntity.builder().id(ATTEMPT.toString()).organizationId(ORGANIZATION).practicalChallenge(challenge()).studentId(STUDENT.toString())
                .courseCohortId(COHORT.toString()).submissionDatetime(Instant.parse("2026-10-13T12:00:00Z"))
                .practicalChallenge(challenge()).llmAllowed(false).build();
    }

    private ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity challenge() {
        return ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.builder()
                .organizationId(ORGANIZATION).challengeId(UUID.randomUUID().toString())
                .courseId(UUID.randomUUID().toString()).build();
    }

    private MotorDeliveryEntity row(String kind) {
        UUID id = UUID.randomUUID();
        return MotorDeliveryEntity.builder().id(id).attemptId(ATTEMPT.toString()).organizationId(ORGANIZATION)
                .identityKey(kind).kind(kind)
                .body("CORRECTION".equals(kind)
                        ? "{\"event_id\":\"" + id + "\",\"event_type\":\"CHALLENGE_CORRECTED\",\"event_version\":1,"
                        + "\"timestamp\":\"2026-10-13T12:00:00Z\",\"producer\":\"tema-05-practical-challenge-service\","
                        + "\"payload\":{\"attempt_id\":\"" + ATTEMPT + "\",\"quality\":80,\"status\":\"COMPLETED\"}}"
                        : "{\"source_event_id\":\"" + id + "\",\"source_event_type\":\"SCORE_DEFERRED\"}")
                .status("PENDING").createdAt(Instant.now()).nextAttemptAt(Instant.now())
                .traceparent("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01").requestId("request-test").build();
    }

    private String path() {
        return "/api/engine-challenge/attempts/" + ATTEMPT + "/ai-evaluation";
    }
}
