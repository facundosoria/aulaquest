package ar.edu.utn.frc.tup.p4.attempts.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.GradeRectificationFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.RectifiedCriterion;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Verifies the envelope reader of challenges.events and its default producers (#295). */
class ChallengeEventEnvelopesTest {

    private final EventOrganizationGuard organizationGuard = Mockito.mock(EventOrganizationGuard.class);
    private final ChallengeEventEnvelopes envelopes = new ChallengeEventEnvelopes(new ObjectMapper(),
            List.of(ChallengeEventEnvelopes.DEFAULT_PRACTICAL.split(",")),
            List.of(ChallengeEventEnvelopes.DEFAULT_THEORETICAL.split(",")), organizationGuard);

    @Test
    void theDefaultsAcceptTheCurrentAndTheNewTema05Names() {
        assertThat(envelopes.practicalProducers())
                .containsExactly("practical-challenge-service", "tema-05-practical-challenge-service");
    }

    @Test
    void theDefaultsAcceptTheCurrentAndTheNewTema04Names() {
        assertThat(envelopes.theoreticalProducers())
                .containsExactly("theoretical-challenge-service", "tema-04-theoretical-challenge-service");
    }

    @Test
    void theDefaultsNeverAcceptTheEngineOwnProducer() {
        assertThat(envelopes.ownerOf("tema-03-challenges-service")).isEmpty();
    }

    @Test
    void ownerOfTellsTheContentOwner() {
        assertThat(envelopes.ownerOf("tema-05-practical-challenge-service")).contains(ChallengeType.PRACTICAL);
        assertThat(envelopes.ownerOf("tema-04-theoretical-challenge-service")).contains(ChallengeType.THEORETICAL);
    }

    @Test
    void anUnlistedContentNameIsReportedThroughTheReader() {
        assertThat(envelopes.isUnlistedContentProducer("tema-05-other-service")).isTrue();
        assertThat(envelopes.isUnlistedContentProducer("tema-05-practical-challenge-service")).isFalse();
    }

    @Test
    void parseReadsTheSnakeCaseEnvelope() {
        JsonNode event = envelopes.parse(
                "{\"event_id\":\"e-1\",\"producer\":\"tema-05-practical-challenge-service\",\"event_version\":1}");

        assertThat(event.path("producer").asText()).isEqualTo("tema-05-practical-challenge-service");
        assertThat(event.path("event_version").asInt()).isEqualTo(1);
    }

    @Test
    void fieldReadsTextNumbersAndBlanksSafely() {
        JsonNode event = envelopes.parse("{\"producer\":\"tema-05-practical-challenge-service\","
                + "\"event_version\":1,\"event_type\":null}");

        assertThat(envelopes.field(event, "producer")).isEqualTo("tema-05-practical-challenge-service");
        assertThat(envelopes.field(event, "event_version")).isEqualTo("1");
        assertThat(envelopes.field(event, "event_type")).isEmpty();
        assertThat(envelopes.field(event, "event_id")).isEmpty();
    }

    @Test
    void parseRejectsAMessageThatIsNotJson() {
        assertThatThrownBy(() -> envelopes.parse("not-json")).isInstanceOf(JacksonException.class);
    }

    @Test
    void aConfigurationWithoutPracticalProducersFailsAtStartup() {
        assertThatThrownBy(() -> new ChallengeEventEnvelopes(new ObjectMapper(), List.of(),
                List.of("theoretical-challenge-service"), Mockito.mock(EventOrganizationGuard.class)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void organizationGuardsDelegateToTheInjectedGuard() {
        JsonNode event = envelopes.parse("{\"organization_id\":\"11111111-1111-1111-1111-111111111111\"}");
        UUID id = UUID.fromString("22222222-2222-2222-2222-222222222222");

        envelopes.requireChallengeOrganization(event, id);
        envelopes.requireAttemptOrganization(event, id);

        verify(organizationGuard).requireChallenge(event, id);
        verify(organizationGuard).requireAttempt(event, id);
    }

    @Test
    void eventClassificationMatchesOwnerAndKnownTypes() {
        assertThat(envelopes.isContentEvent(ChallengeType.PRACTICAL, "PRACTICAL_CONTENT_PERSISTED")).isTrue();
        assertThat(envelopes.isContentEvent(ChallengeType.PRACTICAL, "THEORETICAL_CONTENT_PERSISTED")).isFalse();
        assertThat(envelopes.isContentEvent(ChallengeType.THEORETICAL, "THEORETICAL_CONTENT_PERSISTED")).isTrue();
        assertThat(envelopes.isContentEvent(ChallengeType.THEORETICAL, "OTHER")).isFalse();

        assertThat(envelopes.isAttemptEvent(AttemptFactTransitions.FINALIZED)).isTrue();
        assertThat(envelopes.isAttemptEvent(AttemptFactTransitions.CORRECTED)).isTrue();
        assertThat(envelopes.isAttemptEvent(AttemptGradeRectification.RECTIFIED)).isTrue();
        assertThat(envelopes.isAttemptEvent("OTHER")).isFalse();
    }

    @Test
    void rectificationReadsExactDecimalsAndOptionalMinimumsWaived() {
        UUID attemptId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        JsonNode withWaiver = envelopes.parse("{\"grade_revision\":2,\"previous_quality\":45.50,"
                + "\"quality\":80.25,\"audit_id\":\"aud-1\",\"reason\":\"regrade\","
                + "\"performed_by_user_id\":\"prof-1\",\"rectified_at\":\"2026-11-12T10:00:00Z\","
                + "\"minimums_waived\":true}");
        JsonNode withoutWaiver = envelopes.parse("{\"grade_revision\":1,\"previous_quality\":50,"
                + "\"quality\":75,\"rectified_at\":\"2026-11-12T10:00:00Z\"}");

        GradeRectificationFact fact = envelopes.rectification(attemptId, withWaiver);
        assertThat(fact.attemptId()).isEqualTo(attemptId);
        assertThat(fact.gradeRevision()).isEqualTo(2);
        assertThat(fact.previousQuality()).isEqualByComparingTo(new BigDecimal("45.50"));
        assertThat(fact.quality()).isEqualByComparingTo(new BigDecimal("80.25"));
        assertThat(fact.auditId()).isEqualTo("aud-1");
        assertThat(fact.reason()).isEqualTo("regrade");
        assertThat(fact.performedByUserId()).isEqualTo("prof-1");
        assertThat(fact.rectifiedAt()).isEqualTo(Instant.parse("2026-11-12T10:00:00Z"));
        assertThat(fact.minimumsWaived()).isTrue();

        assertThat(envelopes.rectification(attemptId, withoutWaiver).minimumsWaived()).isFalse();
    }

    @Test
    void rectificationRejectsMalformedFields() {
        UUID attemptId = UUID.randomUUID();
        assertThatThrownBy(() -> envelopes.rectification(attemptId,
                envelopes.parse("{\"grade_revision\":\"two\"}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("revision");
        assertThatThrownBy(() -> envelopes.rectification(attemptId,
                envelopes.parse("{\"grade_revision\":1,\"rectified_at\":\"bad-date\"}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ISO-8601");
        assertThatThrownBy(() -> envelopes.rectification(attemptId,
                envelopes.parse("{\"grade_revision\":1,\"rectified_at\":\"2026-11-12T10:00:00Z\","
                        + "\"minimums_waived\":\"yes\"}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("minimums_waived");
        assertThatThrownBy(() -> envelopes.rectification(attemptId,
                envelopes.parse("{\"grade_revision\":1,\"rectified_at\":\"2026-11-12T10:00:00Z\","
                        + "\"previous_quality\":\"bad\",\"quality\":80}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("previous_quality");
    }

    @Test
    void correctionReadsQualityAndPracticalMinimumsConstraint() {
        JsonNode practical = envelopes.parse("{\"status\":\"CORRECTED\",\"quality\":92.5,"
                + "\"correction_id\":\"corr-1\",\"required_minimums_met\":false}");
        CorrectionFact practicalFact = envelopes.correction(practical, ChallengeType.PRACTICAL);
        assertThat(practicalFact.status()).isEqualTo("CORRECTED");
        assertThat(practicalFact.quality()).isEqualByComparingTo(new BigDecimal("92.5"));
        assertThat(practicalFact.correctionId()).isEqualTo("corr-1");
        assertThat(practicalFact.requiredMinimumsMet()).isFalse();

        JsonNode nullQuality = envelopes.parse("{\"status\":\"FAILED\",\"quality\":null}");
        CorrectionFact theoreticalFact = envelopes.correction(nullQuality, ChallengeType.THEORETICAL);
        assertThat(theoreticalFact.quality()).isNull();
        assertThat(theoreticalFact.requiredMinimumsMet()).isNull();

        assertThatThrownBy(() -> envelopes.correction(
                envelopes.parse("{\"status\":\"CORRECTED\",\"quality\":\"high\"}"), ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("quality");
        assertThatThrownBy(() -> envelopes.correction(practical, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Required minimums");
        assertThatThrownBy(() -> envelopes.correction(
                envelopes.parse("{\"status\":\"CORRECTED\",\"required_minimums_met\":\"true\"}"),
                ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Required minimums");
    }

    @Test
    void rectificationReadsPracticalCriteriaWithDefaultKindAndDimensionsWithCapped() {
        UUID attemptId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        JsonNode criteriaPayload = envelopes.parse("{\"grade_revision\":2,\"previous_quality\":50,\"quality\":75.50,"
                + "\"audit_id\":\"aud-2\",\"reason\":\"regrade\",\"performed_by_user_id\":\"prof-1\","
                + "\"rectified_at\":\"2026-11-12T10:00:00Z\",\"required_minimums_met\":true,"
                + "\"criteria\":["
                + "{\"criterion_id\":\"c1\",\"label\":\"Crit 1\",\"weight\":60.0,\"effective_weight\":60.0,"
                + "\"score\":80.0,\"contribution\":48.0,\"minimum\":50.0,\"minimum_met\":true,"
                + "\"not_applicable\":false,\"source\":\"NON_DETERMINISTIC\"},"
                + "{\"criterion_id\":\"c2\",\"label\":\"Crit 2\",\"weight\":40.0,"
                + "\"score\":68.75,\"contribution\":27.5,\"not_applicable\":false,\"source\":\"DETERMINISTIC\"}"
                + "]}");

        GradeRectificationFact criteriaFact = envelopes.rectification(attemptId, criteriaPayload, ChallengeType.PRACTICAL);

        assertThat(criteriaFact.criteriaValidationError()).isNull();
        assertThat(criteriaFact.requiredMinimumsMet()).isTrue();
        assertThat(criteriaFact.criteria()).hasSize(2);
        RectifiedCriterion first = criteriaFact.criteria().get(0);
        assertThat(first.kind()).isEqualTo(RectifiedCriterion.Kind.CRITERION);
        assertThat(first.criterionId()).isEqualTo("c1");
        assertThat(first.effectiveWeight()).isEqualByComparingTo("60.0");
        assertThat(first.minimumMet()).isTrue();
        assertThat(first.capped()).isNull();
        assertThat(first.source()).isEqualTo(CriterionSource.NON_DETERMINISTIC);
        RectifiedCriterion secondCriterion = criteriaFact.criteria().get(1);
        assertThat(secondCriterion.kind()).isEqualTo(RectifiedCriterion.Kind.CRITERION);
        assertThat(secondCriterion.effectiveWeight()).isNull();
        assertThat(secondCriterion.minimum()).isNull();

        JsonNode dimensionPayload = envelopes.parse("{\"grade_revision\":3,\"previous_quality\":75.50,\"quality\":68.75,"
                + "\"audit_id\":\"aud-2b\",\"reason\":\"dim\",\"performed_by_user_id\":\"prof-1\","
                + "\"rectified_at\":\"2026-11-12T10:00:00Z\","
                + "\"criteria\":["
                + "{\"kind\":\"DIMENSION\",\"criterion_id\":\"CORRECTNESS\",\"weight\":80,\"score\":68.75,"
                + "\"contribution\":55.0,\"capped\":false,\"source\":\"DETERMINISTIC\"},"
                + "{\"kind\":\"DIMENSION\",\"criterion_id\":\"STYLE\",\"weight\":20,\"score\":100.0,"
                + "\"contribution\":0.0,\"capped\":true,\"source\":\"DETERMINISTIC\"}"
                + "]}");

        GradeRectificationFact dimensionFact = envelopes.rectification(
                attemptId, dimensionPayload, ChallengeType.PRACTICAL);

        assertThat(dimensionFact.criteriaValidationError()).isNull();
        assertThat(dimensionFact.criteria()).hasSize(2);
        RectifiedCriterion correctness = dimensionFact.criteria().get(0);
        assertThat(correctness.kind()).isEqualTo(RectifiedCriterion.Kind.DIMENSION);
        assertThat(correctness.criterionId()).isEqualTo("CORRECTNESS");
        assertThat(correctness.capped()).isFalse();
        assertThat(correctness.source()).isEqualTo(CriterionSource.DETERMINISTIC);
        assertThat(dimensionFact.criteria().get(1).capped()).isTrue();
    }

    @Test
    void rectificationCapturesInvalidPracticalCriteriaShapeWithoutThrowing() {
        UUID attemptId = UUID.randomUUID();
        String base = "\"grade_revision\":2,\"previous_quality\":50,\"quality\":75,"
                + "\"audit_id\":\"aud-3\",\"reason\":\"regrade\",\"performed_by_user_id\":\"prof-1\","
                + "\"rectified_at\":\"2026-11-12T10:00:00Z\",";

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"required_minimums_met\":\"true\"}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("boolean");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"score\":\"80\",\"contribution\":40}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("score");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":["
                        + "{\"criterion_id\":\"c1\",\"weight\":50,\"score\":80,\"contribution\":40},"
                        + "{\"criterion_id\":\"c1\",\"weight\":50,\"score\":70,\"contribution\":35}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("duplicate");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"score\":101,\"contribution\":50.5}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("range");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"kind\":\"UNKNOWN\",\"criterion_id\":\"c1\","
                        + "\"weight\":50,\"score\":80,\"contribution\":40}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("kind");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"kind\":\"DIMENSION\",\"criterion_id\":\"OTHER\","
                        + "\"weight\":50,\"score\":80,\"contribution\":40}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("dimension");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"score\":80,\"contribution\":40,\"capped\":true}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("capped");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"not_applicable\":true,\"contribution\":0}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("score");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"not_applicable\":true,\"score\":null,\"contribution\":0}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("score");

        GradeRectificationFact zeroNotApplicable = envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"not_applicable\":true,\"score\":0,\"contribution\":0}]}"),
                ChallengeType.PRACTICAL);
        assertThat(zeroNotApplicable.criteriaValidationError()).isNull();
        assertThat(zeroNotApplicable.criteria()).hasSize(1);
        assertThat(zeroNotApplicable.criteria().get(0).score()).isEqualByComparingTo("0");
        assertThat(zeroNotApplicable.criteria().get(0).notApplicable()).isTrue();

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).isEqualTo("criteria must not be empty");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":["
                        + "{\"criterion_id\":\"c1\",\"weight\":50,\"score\":80,\"contribution\":40},"
                        + "{\"kind\":\"DIMENSION\",\"criterion_id\":\"CORRECTNESS\",\"weight\":50,"
                        + "\"score\":80,\"contribution\":40}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).isEqualTo("mixed kinds");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":-1,"
                        + "\"score\":80,\"contribution\":0}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("weight out of range");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":101,"
                        + "\"score\":80,\"contribution\":0}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("weight out of range");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"effective_weight\":-0.01,\"score\":80,\"contribution\":0}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("effective_weight out of range");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"effective_weight\":100.01,\"score\":80,\"contribution\":0}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("effective_weight out of range");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"score\":-1,\"contribution\":0}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("score out of range");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"score\":80,\"contribution\":-0.5}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("contribution must be non-negative");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"score\":80,\"contribution\":40,\"minimum\":-1}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("minimum out of range");

        assertThat(envelopes.rectification(attemptId,
                envelopes.parse("{" + base + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":50,"
                        + "\"score\":80,\"contribution\":40,\"minimum\":101}]}"),
                ChallengeType.PRACTICAL).criteriaValidationError()).contains("minimum out of range");
    }

    @Test
    void theoreticalRectificationIgnoresNewFieldsEvenWhenMalformed() {
        UUID attemptId = UUID.randomUUID();
        JsonNode payload = envelopes.parse("{\"grade_revision\":2,\"previous_quality\":50,\"quality\":75,"
                + "\"audit_id\":\"aud-4\",\"reason\":\"regrade\",\"performed_by_user_id\":\"prof-1\","
                + "\"rectified_at\":\"2026-11-12T10:00:00Z\",\"required_minimums_met\":\"not-a-bool\","
                + "\"criteria\":\"not-an-array\"}");

        GradeRectificationFact fact = envelopes.rectification(attemptId, payload, ChallengeType.THEORETICAL);

        assertThat(fact.criteria()).isNull();
        assertThat(fact.requiredMinimumsMet()).isNull();
        assertThat(fact.criteriaValidationError()).isNull();
    }
}
