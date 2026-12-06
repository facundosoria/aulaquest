package ar.edu.utn.frc.tup.p4.llm.score;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmCorrectionEntity;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.enums.LlmCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.LlmResultDisposition;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.llm.evaluation.AiEvaluationController;
import ar.edu.utn.frc.tup.p4.llm.evaluation.AiEvaluationExceptionHandler;
import ar.edu.utn.frc.tup.p4.llm.evaluation.AiEvaluationQueryService;
import ar.edu.utn.frc.tup.p4.repositories.LlmCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Actual transactions verify the effective projection, audited conflicts and serialized deduplication. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:llm-result-state;DB_CLOSE_DELAY=-1",
        "spring.jpa.show-sql=false", "app.assessment.mock.enabled=true", "eureka.client.enabled=false",
        "app.assessment.deadline-freeze.enabled=false", "app.llm.outbox-recovery.enabled=false"})
@ExtendWith(OutputCaptureExtension.class)
class LlmResultStateIntegrationTest {
    private static final String LEARNER = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String OTHER_LEARNER = "b5d151f1-9f08-45fd-b067-3bb163021b11";
    private static final String TRACE = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    @Autowired protected ApplicationContext context;
    @Autowired protected LlmScoreProcessor processor;
    @Autowired protected LlmCorrectionJpaRepository corrections;
    @Autowired protected LlmEffectiveResultReader effective;
    @Autowired protected ObjectMapper mapper;
    @MockitoBean protected ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore forwarder;
    @MockitoBean protected EventPublisher publisher;

    @ParameterizedTest
    @ValueSource(strings = {"NO_CHAT", "NO_USABLE_TUTOR_RESPONSE"})
    void keepsNotEvaluatedTerminalWithoutZeroOrAnAutomaticRetry(String reason) {
        AttemptEntity attempt = attempt();
        LlmScoreRecord terminal = event(attempt, "SCORE_NOT_EVALUATED", 0, payload().put("reason", reason));
        processor.process(terminal);
        processor.process(event(attempt, "SCORE_DEFERRED", 10, deferred()));
        processor.process(terminal);

        assertThat(effective.find(attempt.getId())).get().satisfies(result -> {
            assertThat(result.getStatus()).isEqualTo(LlmCorrectionStatus.NOT_EVALUATED);
            assertThat(result.getScore()).isNull();
            assertThat(result.getMessage()).contains(reason).doesNotContain("retry_from");
        });
        assertThat(audit(attempt)).hasSize(2);
        verify(forwarder, times(1)).forward(any());
    }

    @Test
    void servesThePersistedEventOverHttpWithoutReplacingItWithConflictsOrHistory() throws Exception {
        AttemptEntity attempt = attempt();
        var query = context.getBean(AiEvaluationQueryService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new AiEvaluationController(query))
                .addPlaceholderValue("app.api.private-path", "/api/practical-challenge")
                .setControllerAdvice(new GlobalExceptionHandler(), new AiEvaluationExceptionHandler()).build();
        String path = "/api/practical-challenge/attempts/" + attempt.getId() + "/ai-evaluation";
        var owner = new UsernamePasswordAuthenticationToken(LEARNER, null,
                java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_STUDENT")));
        mvc.perform(get(path).principal(owner).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, LEARNER).header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, attempt.getOrganizationId().toString()))
                .andExpect(status().isNotFound());

        ObjectNode payload = calculated(5);
        payload.putObject("justifications").put("clarity", "Questions need more technical context.");
        LlmScoreRecord original = event(attempt, "SCORE_CALCULATED", 0, payload);
        processor.process(original);
        processor.process(original);
        processor.process(event(attempt, "SCORE_CALCULATED", 60, calculated(99)));
        processor.process(event(attempt, "SCORE_CALCULATED", 120, payload));
        processor.process(event(attempt, "SCORE_DEFERRED", 240, deferred()));

        mvc.perform(get(path).principal(owner).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, LEARNER).header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, attempt.getOrganizationId().toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.score").value(5))
                .andExpect(jsonPath("$.attempt_id").value(attempt.getId()))
                .andExpect(jsonPath("$.evaluated_at").value("2026-10-09T12:00:00Z"))
                .andExpect(jsonPath("$.dimensions[?(@.key == 'clarity')].justification")
                        .value(org.hamcrest.Matchers.contains("Questions need more technical context.")))
                .andExpect(jsonPath("$.evaluator").doesNotExist());
        mvc.perform(get(path).principal(new UsernamePasswordAuthenticationToken("other", null,
                java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_STUDENT"))))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, OTHER_LEARNER)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, attempt.getOrganizationId().toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void anUnderReviewResultIsNonTerminalAndTheFinalGradeReplacesIt() {
        AttemptEntity attempt = attempt();
        ObjectNode held = payload().put("review_due_at", "2026-10-10T08:00:00Z");
        held.putNull("challenge_id");
        processor.process(event(attempt, "SCORE_UNDER_REVIEW", 0, held));

        assertThat(effective.find(attempt.getId())).get().satisfies(result -> {
            assertThat(result.getStatus()).isEqualTo(LlmCorrectionStatus.UNDER_REVIEW);
            assertThat(result.getScore()).isNull();
        });

        processor.process(event(attempt, "SCORE_CALCULATED", 60, calculated(70)));

        assertThat(effective.find(attempt.getId())).get().satisfies(result -> {
            assertThat(result.getStatus()).isEqualTo(LlmCorrectionStatus.DONE);
            assertThat(result.getScore()).isEqualTo(70.0);
        });
        assertThat(audit(attempt)).hasSize(2);
        assertThat(audit(attempt).stream().filter(row -> row.getDisposition() == LlmResultDisposition.APPLIED))
                .hasSize(2);
        verify(forwarder, times(2)).forward(any());
    }

    @Test
    void anUnderReviewResultAfterTheFinalGradeIsHistoryAndNeverReplacesIt() {
        AttemptEntity attempt = attempt();
        processor.process(event(attempt, "SCORE_CALCULATED", 0, calculated(70)));
        processor.process(event(attempt, "SCORE_UNDER_REVIEW", 60,
                payload().put("review_due_at", "2026-10-10T08:00:00Z")));

        assertThat(effective.find(attempt.getId())).get().satisfies(result ->
                assertThat(result.getStatus()).isEqualTo(LlmCorrectionStatus.DONE));
        assertThat(audit(attempt).stream().filter(row -> row.getDisposition() == LlmResultDisposition.HISTORICAL))
                .hasSize(1);
        verify(forwarder, times(1)).forward(any());
    }

    @Test
    void makesExhaustionTerminalAndNeverTreatsItAsAZeroGrade() {
        AttemptEntity attempt = attempt();
        processor.process(event(attempt, "SCORE_DEFERRED", 0, deferred()));
        processor.process(event(attempt, "SCORE_DEFERRED_RETRY_EXHAUSTED", 60,
                payload().put("attempt_count", 9).put("occurred_at", "2026-10-09T12:01:00Z")));
        processor.process(event(attempt, "SCORE_DEFERRED", 120, deferred()));

        assertThat(effective.find(attempt.getId())).get().satisfies(result -> {
            assertThat(result.getStatus()).isEqualTo(LlmCorrectionStatus.ERROR);
            assertThat(result.getScore()).isNull();
            assertThat(result.getMessage()).contains("\"attempt_count\":9");
        });
        assertThat(audit(attempt)).hasSize(3);
        verify(forwarder, times(2)).forward(any());
    }

    @Test
    void servesAnExhaustedEvaluationAsNotEvaluatedOverHttpInsteadOfAnEmptyNotFound() throws Exception {
        AttemptEntity attempt = attempt();
        processor.process(event(attempt, "SCORE_DEFERRED", 0, deferred()));
        processor.process(event(attempt, "SCORE_DEFERRED_RETRY_EXHAUSTED", 60,
                payload().put("attempt_count", 9).put("occurred_at", "2026-10-09T12:01:00Z")));
        var query = context.getBean(AiEvaluationQueryService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new AiEvaluationController(query))
                .addPlaceholderValue("app.api.private-path", "/api/practical-challenge")
                .setControllerAdvice(new GlobalExceptionHandler(), new AiEvaluationExceptionHandler()).build();
        var owner = new UsernamePasswordAuthenticationToken(LEARNER, null,
                java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_STUDENT")));

        mvc.perform(get("/api/practical-challenge/attempts/" + attempt.getId() + "/ai-evaluation").principal(owner)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, LEARNER)
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, attempt.getOrganizationId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_EVALUATED"))
                .andExpect(jsonPath("$.not_evaluated_reason").value("EVALUATION_FAILED"))
                .andExpect(jsonPath("$.score").doesNotExist());
    }

    @Test
    void acceptsTheFirstTerminalResultEvenWhenItsTimestampPredatesAPendingEvent() {
        AttemptEntity attempt = attempt();
        processor.process(event(attempt, "SCORE_DEFERRED", 120, deferred()));
        processor.process(event(attempt, "SCORE_CALCULATED", 0, calculated(87)));
        processor.process(event(attempt, "SCORE_DEFERRED", 240, deferred()));

        assertThat(effective.find(attempt.getId())).get().satisfies(result -> {
            assertThat(result.getStatus()).isEqualTo(LlmCorrectionStatus.DONE);
            assertThat(result.getScore()).isEqualTo(87.0);
            assertThat(result.getResponseDatetime()).isEqualTo(Instant.parse("2026-10-09T12:00:00Z"));
        });
        verify(forwarder, times(2)).forward(any());
    }

    @Test
    void recordsConflictingTerminalEventsForInterventionWithoutApplyingArrivalOrder(CapturedOutput output) {
        AttemptEntity attempt = attempt();
        ObjectNode first = calculated(87);
        first.putObject("justifications").put("clarity", "private explanation fixture");
        processor.process(event(attempt, "SCORE_CALCULATED", 0, first));
        processor.process(event(attempt, "SCORE_CALCULATED", 60, calculated(20)));
        processor.process(event(attempt, "SCORE_NOT_EVALUATED", 120, payload().put("reason", "NO_CHAT")));

        assertThat(effective.find(attempt.getId())).get().extracting(LlmCorrectionEntity::getScore).isEqualTo(87.0);
        assertThat(audit(attempt).stream().filter(row -> row.getDisposition() == LlmResultDisposition.CONFLICT))
                .hasSize(2);
        assertThat(output.getOut()).contains("reconciliation required").doesNotContain("private explanation fixture");
        verify(forwarder, times(1)).forward(any());
    }

    @Test
    void keepsAnEquivalentTerminalWithANewIdentityOnlyAsAuditedHistory() {
        AttemptEntity attempt = attempt();
        processor.process(event(attempt, "SCORE_CALCULATED", 0, calculated(87)));
        processor.process(event(attempt, "SCORE_CALCULATED", 60, calculated(87)));

        assertThat(audit(attempt)).hasSize(2);
        assertThat(audit(attempt).stream().filter(row -> row.getDisposition() == LlmResultDisposition.HISTORICAL))
                .hasSize(1);
        verify(forwarder, times(1)).forward(any());
    }

    @Test
    void keepsAnOlderPendingEventOnlyAsHistory() {
        AttemptEntity attempt = attempt();
        LlmScoreRecord newer = event(attempt, "SCORE_DEFERRED", 120, deferred());
        processor.process(newer);
        processor.process(event(attempt, "SCORE_DEFERRED", 0, deferred()));

        assertThat(effective.find(attempt.getId())).get().extracting(LlmCorrectionEntity::getLlmCallId)
                .isEqualTo(newer.eventId());
        verify(forwarder, times(1)).forward(any());
    }

    @Test
    void rollsBackPersistenceWhenTheForwardingBoundaryFails() {
        AttemptEntity attempt = attempt();
        doThrow(new IllegalStateException("Test forwarding failure")).when(forwarder).forward(any());

        assertThatThrownBy(() -> processor.process(event(attempt, "SCORE_CALCULATED", 0, calculated(87))))
                .isInstanceOf(IllegalStateException.class);

        assertThat(audit(attempt)).isEmpty();
        assertThat(effective.find(attempt.getId())).isEmpty();
    }

    @Test
    void serializesConcurrentDeliveryOfTheSameEvent() throws Exception {
        AttemptEntity attempt = attempt();
        LlmScoreRecord record = event(attempt, "SCORE_NOT_EVALUATED", 0, payload().put("reason", "NO_CHAT"));
        processConcurrently(record, record);

        assertThat(audit(attempt)).hasSize(1);
        verify(forwarder, times(1)).forward(any());
    }

    @Test
    void serializesContradictoryTerminalsWithDifferentEventIds() throws Exception {
        AttemptEntity attempt = attempt();
        processConcurrently(event(attempt, "SCORE_CALCULATED", 0, calculated(87)),
                event(attempt, "SCORE_NOT_EVALUATED", 60, payload().put("reason", "NO_CHAT")));

        assertThat(audit(attempt)).hasSize(2);
        assertThat(audit(attempt).stream().filter(row -> row.getDisposition() == LlmResultDisposition.APPLIED)).hasSize(1);
        assertThat(audit(attempt).stream().filter(row -> row.getDisposition() == LlmResultDisposition.CONFLICT)).hasSize(1);
        verify(forwarder, times(1)).forward(any());
    }

    protected AttemptEntity attempt() {
        return new AttemptFixture(context).createAttempt(LEARNER);
    }

    protected List<LlmCorrectionEntity> audit(AttemptEntity attempt) {
        return corrections.findAll().stream().filter(row -> row.getAttempt().getId().equals(attempt.getId())).toList();
    }

    private void processConcurrently(LlmScoreRecord first, LlmScoreRecord second) throws Exception {
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var one = workers.submit(() -> { start.await(); return processor.process(first); });
            var two = workers.submit(() -> { start.await(); return processor.process(second); });
            start.countDown();
            assertThat(one.get(20, TimeUnit.SECONDS)).isTrue();
            assertThat(two.get(20, TimeUnit.SECONDS)).isTrue();
        }
    }

    private ObjectNode payload() {
        return mapper.createObjectNode();
    }

    private ObjectNode deferred() {
        return payload().put("reason", "MODEL_UNAVAILABLE").put("retry_from", "2026-10-09T12:30:00Z");
    }

    private ObjectNode calculated(int score) {
        ObjectNode payload = payload().put("score", score).put("rubric_kind", "DEFAULT_INSTITUTIONAL")
                .put("rubric_version_id", "d13396e1-0643-4c8f-b895-e88743790ad7");
        payload.putObject("dimensions").put("autonomy", 80).put("clarity", 81).put("progression", 82)
                .put("compliance", 83).put("efficiency", 84);
        payload.putObject("evaluator").put("provider", "fake").put("model", "fixture");
        return payload;
    }

    private LlmScoreRecord event(AttemptEntity attempt, String type, long seconds, ObjectNode fields) {
        String eventId = UUID.randomUUID().toString();
        ObjectNode payload = fields.deepCopy().put("attempt_id", attempt.getId())
                .put("course_cohort_id", attempt.getCourseCohortId()).put("learner_id", LEARNER);
        ObjectNode envelope = mapper.createObjectNode().put("event_id", eventId).put("event_type", type)
                .put("event_version", 1).put("timestamp", Instant.parse("2026-10-09T12:00:00Z").plusSeconds(seconds).toString())
                .put("producer", "tema-07-llm-service");
        envelope.set("payload", payload);
        return new LlmScoreRecord(attempt.getId(), eventId, type, TRACE, "result-fixture", null, envelope.toString());
    }
}
