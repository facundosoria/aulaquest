package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.engine.motor.PublishedGradeStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorAiProperties;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryEntity;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryRepository;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore;
import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Exercises actual publisher routing and stored JSON for both correction transports. */
class AttemptEventReportingContractTest {
    private static final UUID ORGANIZATION = UUID.fromString("82000000-0000-4000-8000-000000000001");
    private static final UUID CORRECTION = UUID.fromString("82000000-0000-4000-8000-000000000002");
    private static final String ATTEMPT = "82000000-0000-4000-8000-000000000003";
    private static final String CHALLENGE = "82000000-0000-4000-8000-000000000004";
    private static final String COURSE = "82000000-0000-4000-8000-000000000005";
    private static final String COHORT = "82000000-0000-4000-8000-000000000006";
    private static final String STUDENT = "82000000-0000-4000-8000-000000000007";
    private static final Instant DEADLINE = Instant.parse("2026-11-01T12:00:00Z");
    private static final BigDecimal QUALITY = new BigDecimal("87.50");
    private static final List<CorrectedCriterion> CRITERIA = List.of(
            new CorrectedCriterion("functional_correctness", null, new BigDecimal("100"), QUALITY));
    private final PlatformEventBusProperties bus = new PlatformEventBusProperties();
    private final PlatformEventOutboxRepository platformRows = mock(PlatformEventOutboxRepository.class);
    private final MotorDeliveryRepository motorRows = mock(MotorDeliveryRepository.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final PublishedGradeStore grades = mock(PublishedGradeStore.class);
    private final EventPublisher platform = new EventPublisher(bus, new PlatformEventOutboxService(platformRows, bus),
            mock(PracticalChallengeJpaRepository.class), attempts);

    @ParameterizedTest
    @CsvSource({"false,COMPLETED", "true,COMPLETED", "false,NO_COMPILE", "true,NO_COMPILE",
            "false,ERROR", "true,ERROR"})
    void bothRolloutModesKeepCorrectionFactsAndAddTheSameReportingContext(boolean aiEnabled,
            EngineCorrectionStatus status) {
        var attempt = attempt();
        var publisher = publisher(aiEnabled, attempt);
        BigDecimal grade = status == EngineCorrectionStatus.COMPLETED ? QUALITY : null;

        publisher.publish(ATTEMPT, status, grade, CORRECTION, CRITERIA);

        String body = correctionBody(aiEnabled && status == EngineCorrectionStatus.COMPLETED);
        JsonNode envelope = PlatformEventOutboxService.wireMapper().readTree(body);
        assertThat(envelope.get("event_type").asText()).isEqualTo("CHALLENGE_CORRECTED");
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.get("producer").asText()).isEqualTo("tema-05-practical-challenge-service");
        assertThat(envelope.get("organization_id").asText()).isEqualTo(ORGANIZATION.toString());
        JsonNode payload = envelope.get("payload");
        assertContext(payload);
        assertThat(payload.get("status").asText()).isEqualTo(status.name());
        assertThat(payload.get("correction_id").asText()).isEqualTo(CORRECTION.toString());
        assertThat(payload.has("required_minimums_met")).isFalse();
        if (status == EngineCorrectionStatus.COMPLETED) {
            assertThat(payload.get("quality").decimalValue()).isEqualByComparingTo(QUALITY);
            assertThat(payload.get("criteria").get(0).get("score").decimalValue()).isEqualByComparingTo(QUALITY);
            verify(grades).recordFirst(ATTEMPT, status, QUALITY, CORRECTION, null);
        } else {
            assertThat(payload.get("quality").isNull()).isTrue();
            assertThat(payload.get("criteria").isNull()).isTrue();
        }
        assertThat(body).doesNotContain("private-statement", "private-solution", "private-chat", "requested-untrusted-course");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void mandatoryConditionVetoSurvivesBothTransports(boolean aiEnabled) {
        var publisher = publisher(aiEnabled, attempt());
        var criteria = List.of(new CorrectedCriterion("functional_correctness", null,
                new BigDecimal("100"), BigDecimal.ZERO));

        publisher.publishVetoed(ATTEMPT, EngineCorrectionStatus.COMPLETED, BigDecimal.ZERO, CORRECTION, criteria);

        var payload = PlatformEventOutboxService.wireMapper().readTree(correctionBody(aiEnabled)).get("payload");
        assertContext(payload);
        assertThat(payload.get("required_minimums_met").booleanValue()).isFalse();
        assertThat(payload.get("quality").decimalValue()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(payload.get("criteria").get(0).get("score").decimalValue()).isEqualByComparingTo(BigDecimal.ZERO);
        verify(grades).recordFirst(ATTEMPT, EngineCorrectionStatus.COMPLETED, BigDecimal.ZERO, CORRECTION, false);
    }

    @ParameterizedTest
    @CsvSource({"-1,false,false", "0,false,false", "1,false,true", "0,true,false", "3600,true,true"})
    void submissionLatenessComparesTheRecordedDeliveryWithTheAcademicDeadline(long seconds, boolean automatic, boolean late) {
        var attempt = attemptBuilder().deadline(DEADLINE).freezeMode(automatic ? "AUTO_DEADLINE" : null).build();
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt));
        var original = new AttemptFinalizedPayload(ATTEMPT, DEADLINE.plusSeconds(seconds));

        platform.publishAttemptFinalized(original);

        var captured = ArgumentCaptor.forClass(PlatformEventOutboxEntity.class);
        verify(platformRows).save(captured.capture());
        var payload = PlatformEventOutboxService.wireMapper().readTree(captured.getValue().getEventBody()).get("payload");
        assertContext(payload);
        assertThat(payload.get("is_late").booleanValue()).isEqualTo(late);
        assertThat(payload.get("deadline").asText()).isEqualTo(DEADLINE.toString());
        assertThat(payload.get("submitted_at").asText()).isEqualTo(original.getSubmittedAt().toString());
        assertThat(original.getCourseId()).isNull();
    }

    @Test
    void missingLegacyIdentitiesAndDeadlineRemainUnknownWithoutBorrowingAnotherCourse() {
        var attempt = attemptBuilder().studentId(null).courseCohortId(null)
                .practicalChallenge(PracticalChallengeEntity.builder()
                        .organizationId(ORGANIZATION).courseCohortId(COHORT).build()).build();

        var enriched = AttemptEventPayloads.finalized(new AttemptFinalizedPayload(ATTEMPT, DEADLINE), attempt);

        assertThat(enriched.getCourseId()).isNull();
        assertThat(enriched.getStudentId()).isNull();
        assertThat(enriched.getChallengeId()).isNull();
        assertThat(enriched.getCourseCohortId()).isEqualTo(COHORT);
        assertThat(enriched.getDeadline()).isNull();
        assertThat(enriched.getLate()).isNull();
    }

    @Test
    void missingFreezeInstantCannotInventALatenessVerdict() {
        var attempt = attemptBuilder().deadline(DEADLINE).build();

        assertThat(AttemptEventPayloads.finalized(new AttemptFinalizedPayload(ATTEMPT, null), attempt).getLate())
                .isNull();
    }

    @Test
    void globalPlanMinimumAndOriginalCriteriaSurviveEnrichment() {
        var original = new ChallengeCorrectedPayload(ATTEMPT, QUALITY, "COMPLETED", CORRECTION, CRITERIA, false);

        var enriched = AttemptEventPayloads.corrected(original, attempt());

        assertThat(enriched.quality()).isEqualTo(QUALITY);
        assertThat(enriched.criteria()).containsExactlyElementsOf(CRITERIA);
        assertThat(enriched.requiredMinimumsMet()).isFalse();
        assertThat(enriched.correctionId()).isEqualTo(CORRECTION);
        assertThat(original.courseId()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void neitherTransportCanAttachAnotherOrganizationsReportingContext(boolean aiEnabled) {
        var attempt = attemptBuilder().practicalChallenge(PracticalChallengeEntity.builder()
                .organizationId(UUID.randomUUID()).courseId("foreign-course").build()).build();
        var publisher = publisher(aiEnabled, attempt);

        assertThatThrownBy(() -> publisher.publish(ATTEMPT, EngineCorrectionStatus.COMPLETED, QUALITY, CORRECTION))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("organization");

        verify(platformRows, never()).save(any());
        verify(motorRows, never()).save(any());
        verify(grades, never()).recordFirst(any(), any(), any(), any(), any());
    }

    private MotorCorrectionPublisher publisher(boolean aiEnabled, AttemptEntity attempt) {
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        var properties = new MotorAiProperties();
        properties.setEnabled(aiEnabled);
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper().registerModule(new JavaTimeModule());
        var motor = new MotorDeliveryStore(motorRows, properties, mapper, new KafkaCorrelationContext(), attempts, bus);
        return new MotorCorrectionPublisher(platform, motor, grades);
    }

    private String correctionBody(boolean motorTransport) {
        if (motorTransport) {
            var captured = ArgumentCaptor.forClass(MotorDeliveryEntity.class);
            verify(motorRows).save(captured.capture());
            verify(platformRows, never()).save(any());
            assertThat(captured.getValue().getAttemptId()).isEqualTo(ATTEMPT);
            return captured.getValue().getBody();
        }
        var captured = ArgumentCaptor.forClass(PlatformEventOutboxEntity.class);
        verify(platformRows).save(captured.capture());
        verify(motorRows, never()).save(any());
        assertThat(captured.getValue().getMessageKey()).isEqualTo(ATTEMPT);
        return captured.getValue().getEventBody();
    }

    private void assertContext(JsonNode payload) {
        assertThat(payload.get("attempt_id").asText()).isEqualTo(ATTEMPT);
        assertThat(payload.get("course_id").asText()).isEqualTo(COURSE);
        assertThat(payload.get("course_cohort_id").asText()).isEqualTo(COHORT);
        assertThat(payload.get("student_id").asText()).isEqualTo(STUDENT);
        assertThat(payload.get("challenge_id").asText()).isEqualTo(CHALLENGE);
    }

    private AttemptEntity attempt() {
        return attemptBuilder().build();
    }

    private AttemptEntity.AttemptEntityBuilder attemptBuilder() {
        return AttemptEntity.builder().id(ATTEMPT).organizationId(ORGANIZATION).studentId(STUDENT)
                .courseCohortId(COHORT).requestedCourseId("requested-untrusted-course").llmAllowed(false)
                .frozenStatement("private-statement").statementAtStart("private-solution")
                .llmConversationId("private-chat")
                .practicalChallenge(PracticalChallengeEntity.builder().id("local-challenge").challengeId(CHALLENGE)
                        .courseId(COURSE).courseCohortId("challenge-cohort").organizationId(ORGANIZATION).build());
    }
}
