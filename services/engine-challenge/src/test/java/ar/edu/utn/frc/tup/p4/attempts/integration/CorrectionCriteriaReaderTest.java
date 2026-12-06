package ar.edu.utn.frc.tup.p4.attempts.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.attempts.model.CriterionScore;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Strictness contract of the rubric reader shared by the live correction event and the recovery plan:
 * identifiers and grade inputs fail loudly, while the fields that only explain a criterion degrade.
 */
class CorrectionCriteriaReaderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonNode json(String text) {
        return MAPPER.readTree(text);
    }

    @Test
    void readsAFullEventCriterionWithEveryPublishedField() {
        JsonNode declared = json("""
                [{"criterion_id":"unit-tests","label":"Unit tests","weight":60,"score":80,
                  "description":"Hidden tests","source":"deterministic","effective_weight":60,
                  "not_applicable":false,"minimum":50,"minimum_met":true,"feedback":"Good coverage"}]
                """);

        CriterionScore criterion = CorrectionCriteriaReader.eventCriteria(declared).get(0);

        assertThat(criterion.criterionId()).isEqualTo("unit-tests");
        assertThat(criterion.label()).isEqualTo("Unit tests");
        assertThat(criterion.weight()).isEqualByComparingTo("60");
        assertThat(criterion.score()).isEqualByComparingTo("80");
        assertThat(criterion.description()).isEqualTo("Hidden tests");
        assertThat(criterion.source()).isEqualTo(CriterionSource.DETERMINISTIC);
        assertThat(criterion.effectiveWeight()).isEqualByComparingTo("60");
        assertThat(criterion.notApplicable()).isFalse();
        assertThat(criterion.minimum()).isEqualByComparingTo("50");
        assertThat(criterion.minimumMet()).isTrue();
        assertThat(criterion.feedback()).isEqualTo("Good coverage");
    }

    @Test
    void theOriginalPlanIdentifiesItsCriteriaByItemIdInsteadOfCriterionId() {
        JsonNode plan = json("[{\"item_id\":\"style\",\"weight\":100,\"score\":90}]");

        assertThat(CorrectionCriteriaReader.planCriteria(plan)).extracting(CriterionScore::criterionId)
                .containsExactly("style");
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(plan))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Correction criterion criterion_id must be text");
        assertThatThrownBy(() -> CorrectionCriteriaReader.planCriteria(
                json("[{\"criterion_id\":\"style\",\"weight\":100,\"score\":90}]")))
                .hasMessage("Correction criterion item_id must be text");
    }

    @Test
    void optionalExplanationFieldsDefaultToAbsent() {
        CriterionScore criterion = CorrectionCriteriaReader
                .eventCriteria(json("[{\"criterion_id\":\"a\",\"weight\":100,\"score\":70}]")).get(0);

        assertThat(criterion.label()).isNull();
        assertThat(criterion.description()).isNull();
        assertThat(criterion.source()).isNull();
        assertThat(criterion.effectiveWeight()).isNull();
        assertThat(criterion.notApplicable()).isFalse();
        assertThat(criterion.minimum()).isNull();
        assertThat(criterion.minimumMet()).isNull();
        assertThat(criterion.feedback()).isNull();
    }

    @Test
    void explicitNullsAreTreatedLikeMissingOptionalFields() {
        CriterionScore criterion = CorrectionCriteriaReader.eventCriteria(json("""
                [{"criterion_id":"a","label":null,"weight":100,"score":70,"effective_weight":null,
                  "not_applicable":null,"minimum":null,"minimum_met":null,"feedback":null}]
                """)).get(0);

        assertThat(criterion.label()).isNull();
        assertThat(criterion.notApplicable()).isFalse();
        assertThat(criterion.effectiveWeight()).isNull();
    }

    @Test
    void anUnknownSourceDegradesToAbsentInsteadOfBlockingTheGrade() {
        CriterionScore criterion = CorrectionCriteriaReader.eventCriteria(json(
                "[{\"criterion_id\":\"a\",\"weight\":100,\"score\":70,\"source\":\"PSYCHIC\"}]")).get(0);

        assertThat(criterion.source()).isNull();
    }

    @Test
    void anExcludedCriterionMayOmitItsScoreAndCountsAsZeroWeight() {
        CriterionScore criterion = CorrectionCriteriaReader.eventCriteria(json(
                "[{\"criterion_id\":\"perf\",\"weight\":20,\"not_applicable\":true}]")).get(0);

        assertThat(criterion.notApplicable()).isTrue();
        assertThat(criterion.score()).isEqualByComparingTo("0");
        assertThat(criterion.appliedWeight()).isEqualByComparingTo("0");
    }

    @Test
    void aGradeableCriterionStillRequiresANumericScore() {
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(
                json("[{\"criterion_id\":\"a\",\"weight\":100}]")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Correction criterion score must be a number");
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(
                json("[{\"criterion_id\":\"a\",\"weight\":100,\"score\":\"80\"}]")))
                .hasMessage("Correction criterion score must be a number");
    }

    @Test
    void aMissingOrNonNumericWeightIsRejected() {
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(
                json("[{\"criterion_id\":\"a\",\"score\":50}]")))
                .hasMessage("Correction criterion weight must be a number");
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(
                json("[{\"criterion_id\":\"a\",\"weight\":\"100\",\"score\":50}]")))
                .hasMessage("Correction criterion weight must be a number");
    }

    @Test
    void wronglyTypedOptionalFieldsAreRejectedRatherThanSilentlyCoerced() {
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(
                json("[{\"criterion_id\":\"a\",\"weight\":100,\"score\":50,\"label\":7}]")))
                .hasMessage("Correction criterion label must be text");
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(
                json("[{\"criterion_id\":\"a\",\"weight\":100,\"score\":50,\"not_applicable\":\"yes\"}]")))
                .hasMessage("Correction criterion not_applicable must be a boolean");
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(
                json("[{\"criterion_id\":\"a\",\"weight\":100,\"score\":50,\"minimum\":\"low\"}]")))
                .hasMessage("Correction criterion minimum must be a number");
    }

    @Test
    void aNonTextualIdentifierIsRejected() {
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(
                json("[{\"criterion_id\":12,\"weight\":100,\"score\":50}]")))
                .hasMessage("Correction criterion criterion_id must be text");
    }

    @Test
    void theDeclaredCriteriaMustBeAnArrayOfObjects() {
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(json("{}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Correction criteria must be an array");
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(json("[\"a\"]")))
                .hasMessage("Each correction criterion must be an object");
    }

    @Test
    void anEmptyArrayYieldsNoCriteria() {
        assertThat(CorrectionCriteriaReader.eventCriteria(json("[]"))).isEqualTo(List.of());
    }

    @Test
    void domainRulesOfTheCriterionStillApplyThroughTheReader() {
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(
                json("[{\"criterion_id\":\"a\",\"weight\":0,\"score\":50}]")))
                .hasMessageContaining("weight must be greater than zero");
        assertThatThrownBy(() -> CorrectionCriteriaReader.eventCriteria(
                json("[{\"criterion_id\":\"a\",\"weight\":100,\"score\":101}]")))
                .hasMessageContaining("score must be between 0 and 100");
    }

    @Test
    void readsScoringGuidanceAndFeedbackLanguageFromCorrectionEvent() {
        JsonNode payload = json("""
                {"attempt_id":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                 "status":"COMPLETED","quality":85.00,"feedback_language":"es",
                 "criteria":[
                   {"criterion_id":"clarity","label":"Claridad","weight":100,"score":85,
                    "source":"NON_DETERMINISTIC","scoring_guidance":"Evalua legibilidad y nombres."}
                 ]}
                """);

        CorrectionFact fact = PracticalCorrectionFacts.readEvent(
                UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"),
                payload,
                ChallengeType.PRACTICAL,
                new CorrectionFact("COMPLETED", new BigDecimal("85.00")));

        CriterionScore criterion = fact.criteria().get(0);
        assertThat(criterion.scoringGuidance()).isEqualTo("Evalua legibilidad y nombres.");
        assertThat(criterion.feedbackLanguage()).isEqualTo("es");
    }

    @Test
    void ignoresNonTextFeedbackLanguageInCorrectionEventAndPreservesCorrection() {
        JsonNode payload = json("""
                {"attempt_id":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                 "status":"COMPLETED","quality":85.00,"feedback_language":123,
                 "criteria":[{"criterion_id":"clarity","weight":100,"score":85,
                              "source":"NON_DETERMINISTIC","scoring_guidance":"Evalua legibilidad."}]}
                """);

        CorrectionFact fact = PracticalCorrectionFacts.readEvent(
                UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"),
                payload,
                ChallengeType.PRACTICAL,
                new CorrectionFact("COMPLETED", new BigDecimal("85.00")));

        assertThat(fact.quality()).isEqualByComparingTo("85.00");
        assertThat(fact.criteria()).hasSize(1);
        CriterionScore criterion = fact.criteria().get(0);
        assertThat(criterion.scoringGuidance()).isEqualTo("Evalua legibilidad.");
        assertThat(criterion.feedbackLanguage()).isNull();
    }

    @Test
    void attachesFeedbackLanguageOnlyToNonDeterministicCriteriaInMixedEvent() {
        JsonNode payload = json("""
                {"attempt_id":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                 "status":"COMPLETED","quality":85.00,"feedback_language":"es",
                 "criteria":[
                   {"criterion_id":"unit_tests","label":"Tests","weight":50,"score":90,
                    "source":"DETERMINISTIC","scoring_guidance":"Run unit tests."},
                   {"criterion_id":"clarity","label":"Claridad","weight":50,"score":80,
                    "source":"NON_DETERMINISTIC","scoring_guidance":"Evalua legibilidad."}
                 ]}
                """);

        CorrectionFact fact = PracticalCorrectionFacts.readEvent(
                UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"),
                payload,
                ChallengeType.PRACTICAL,
                new CorrectionFact("COMPLETED", new BigDecimal("85.00")));

        CriterionScore deterministic = fact.criteria().get(0);
        assertThat(deterministic.source()).isEqualTo(CriterionSource.DETERMINISTIC);
        assertThat(deterministic.scoringGuidance()).isEqualTo("Run unit tests.");
        assertThat(deterministic.feedbackLanguage()).isNull();

        CriterionScore nonDeterministic = fact.criteria().get(1);
        assertThat(nonDeterministic.source()).isEqualTo(CriterionSource.NON_DETERMINISTIC);
        assertThat(nonDeterministic.scoringGuidance()).isEqualTo("Evalua legibilidad.");
        assertThat(nonDeterministic.feedbackLanguage()).isEqualTo("es");
    }
}
