package ar.edu.utn.frc.tup.p4.attempts.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Translation of provider correction payloads and recovery plans into one correction fact. */
class PracticalCorrectionFactsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final String TWO_CRITERIA = """
            [{"criterion_id":"tests","weight":70,"score":100},
             {"criterion_id":"style","weight":30,"score":50}]
            """;

    private static JsonNode json(String text) {
        return MAPPER.readTree(text);
    }

    private static JsonNode payload(String criteria) {
        return json("{\"criteria\":" + criteria + "}");
    }

    private static CorrectionFact completed(String quality) {
        return new CorrectionFact("COMPLETED", quality == null ? null : new BigDecimal(quality), "corr-1", 1, true);
    }

    @Test
    void aCompletedPracticalCorrectionReplacesTheReportedQualityWithTheRubricScore() {
        CorrectionFact fact = PracticalCorrectionFacts.readEvent(ATTEMPT, payload(TWO_CRITERIA),
                ChallengeType.PRACTICAL, completed("85"));

        // 100 * 0.70 + 50 * 0.30 = 85.00
        assertThat(fact.quality()).isEqualByComparingTo("85.00");
        assertThat(fact.criteria()).hasSize(2);
        assertThat(fact.correctionId()).isEqualTo("corr-1");
        assertThat(fact.requiredMinimumsMet()).isTrue();
    }

    @Test
    void aReportedQualityThatDisagreesWithTheRubricIsOverriddenNotRejected() {
        CorrectionFact fact = PracticalCorrectionFacts.readEvent(ATTEMPT, payload(TWO_CRITERIA),
                ChallengeType.PRACTICAL, completed("90"));

        assertThat(fact.quality()).isEqualByComparingTo("85.00");
    }

    @Test
    void aMissingProviderGradeStaysMissingEvenWhenTheRubricIsPresent() {
        CorrectionFact fact = PracticalCorrectionFacts.readEvent(ATTEMPT, payload(TWO_CRITERIA),
                ChallengeType.PRACTICAL, completed(null));

        assertThat(fact.quality()).isNull();
        assertThat(fact.criteria()).hasSize(2);
    }

    @Test
    void theoreticalCorrectionsIgnoreAnyCriteriaInThePayload() {
        CorrectionFact original = completed("40");

        CorrectionFact fact = PracticalCorrectionFacts.readEvent(ATTEMPT, payload(TWO_CRITERIA),
                ChallengeType.THEORETICAL, original);

        assertThat(fact.quality()).isEqualByComparingTo("40");
        assertThat(fact.criteria()).isEmpty();
    }

    @Test
    void nonCompletedPracticalCorrectionsIgnoreTheCriteria() {
        CorrectionFact failed = new CorrectionFact("FAILED", null, "corr-1", 1, null);

        CorrectionFact fact = PracticalCorrectionFacts.readEvent(ATTEMPT, payload(TWO_CRITERIA),
                ChallengeType.PRACTICAL, failed);

        assertThat(fact.criteria()).isEmpty();
        assertThat(fact.quality()).isNull();
    }

    @Test
    void aMissingOrNullCriteriaFieldKeepsTheLegacyBehaviour() {
        CorrectionFact missing = PracticalCorrectionFacts.readEvent(ATTEMPT, json("{}"),
                ChallengeType.PRACTICAL, completed("77"));
        CorrectionFact explicitNull = PracticalCorrectionFacts.readEvent(ATTEMPT, json("{\"criteria\":null}"),
                ChallengeType.PRACTICAL, completed("77"));

        assertThat(missing.quality()).isEqualByComparingTo("77");
        assertThat(missing.criteria()).isEmpty();
        assertThat(explicitNull.quality()).isEqualByComparingTo("77");
    }

    @Test
    void anEmptyCriteriaArrayKeepsTheReportedQuality() {
        CorrectionFact fact = PracticalCorrectionFacts.readEvent(ATTEMPT, payload("[]"),
                ChallengeType.PRACTICAL, completed("77"));

        assertThat(fact.quality()).isEqualByComparingTo("77");
    }

    @Test
    void anInvalidReportedGradeBlocksTheRubricReplacement() {
        for (String invalid : new String[] {"-1", "100.01", "50.123"}) {
            assertThatThrownBy(() -> PracticalCorrectionFacts.readEvent(ATTEMPT, payload(TWO_CRITERIA),
                    ChallengeType.PRACTICAL, completed(invalid)))
                    .as("reported grade %s", invalid)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Completed practical correction needs a valid score");
        }
    }

    @Test
    void criteriaWhoseWeightsDoNotAddUpTo100AreRejected() {
        assertThatThrownBy(() -> PracticalCorrectionFacts.readEvent(ATTEMPT,
                payload("[{\"criterion_id\":\"a\",\"weight\":60,\"score\":100}]"),
                ChallengeType.PRACTICAL, completed("60")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("criterion weights must add up to 100");
    }

    @Test
    void theRevisionAndIdentityOfTheProviderCorrectionSurviveTheTranslation() {
        CorrectionFact rectified = new CorrectionFact("COMPLETED", new BigDecimal("85"), " corr-9 ", 3, false);

        CorrectionFact fact = PracticalCorrectionFacts.readEvent(ATTEMPT, payload(TWO_CRITERIA),
                ChallengeType.PRACTICAL, rectified);

        assertThat(fact.gradeRevision()).isEqualTo(3);
        assertThat(fact.rectified()).isTrue();
        assertThat(fact.correctionId()).isEqualTo("corr-9");
        assertThat(fact.requiredMinimumsMet()).isFalse();
    }

    @Test
    void aPlanBuildsTheOriginalBreakdownFromItsItems() {
        JsonNode plan = json("{\"items\":" + TWO_CRITERIA.replace("criterion_id", "item_id") + "}");

        CorrectionFact fact = PracticalCorrectionFacts.readPlan(ATTEMPT, plan, completed("85"));

        assertThat(fact.criteria()).hasSize(2);
        assertThat(fact.quality()).isEqualByComparingTo("85.00");
    }

    @Test
    void aLegacyOrAbsentPlanLeavesTheCorrectionUntouched() {
        CorrectionFact original = completed("85");

        assertThat(PracticalCorrectionFacts.readPlan(ATTEMPT, null, original)).isSameAs(original);
        assertThat(PracticalCorrectionFacts.readPlan(ATTEMPT, json("null"), original)).isSameAs(original);
    }

    @Test
    void aNonCompletedCorrectionIgnoresItsPlan() {
        CorrectionFact failed = new CorrectionFact("FAILED", null, "corr-1", 1, null);

        assertThat(PracticalCorrectionFacts.readPlan(ATTEMPT, json("{\"items\":[]}"), failed)).isSameAs(failed);
    }

    @Test
    void aCompletedPlanNeedsANonEmptyItemsArray() {
        for (String plan : new String[] {"[]", "{}", "{\"items\":[]}", "{\"items\":{}}"}) {
            assertThatThrownBy(() -> PracticalCorrectionFacts.readPlan(ATTEMPT, json(plan), completed("85")))
                    .as("plan %s", plan)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Completed grading plan needs a nonempty items array");
        }
    }

    @Test
    void aCompletedPlanNeedsAnExplicitMinimumConstraint() {
        CorrectionFact withoutMinimums = new CorrectionFact("COMPLETED", new BigDecimal("85"), "corr-1", 1, null);
        JsonNode plan = json("{\"items\":" + TWO_CRITERIA.replace("criterion_id", "item_id") + "}");

        assertThatThrownBy(() -> PracticalCorrectionFacts.readPlan(ATTEMPT, plan, withoutMinimums))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Completed grading plan needs an explicit minimum constraint");
    }

    @Test
    void supportedFeedbackLanguagesAreNormalizedAndAttachedToNonDeterministicCriteria() {
        String[][] cases = {{"\"es\"", "es"}, {"\"EN\"", "en"}, {"\" Pt \"", "pt"}, {"\"  eS  \"", "es"}};
        for (String[] entry : cases) {
            ListAppender<ILoggingEvent> appender = attachWarningAppender();
            try {
                CorrectionFact fact = PracticalCorrectionFacts.readEvent(
                        ATTEMPT, payloadWithLanguage(entry[0]), ChallengeType.PRACTICAL, completed("85"));

                assertThat(fact.quality()).isEqualByComparingTo("85.00");
                assertThat(fact.criteria().get(0).feedbackLanguage()).isNull();
                assertThat(fact.criteria().get(1).feedbackLanguage()).isEqualTo(entry[1]);
                assertThat(appender.list)
                        .filteredOn(event -> event.getLevel() == Level.WARN)
                        .isEmpty();
            } finally {
                detachAppender(appender);
            }
        }
    }

    @Test
    void nonTextFeedbackLanguageWarnsAndPreservesCorrectionProcessing() {
        for (String rawLanguage : new String[] {"42", "123", "true", "{}", "[]"}) {
            assertInvalidFeedbackLanguagePreservesCorrection(rawLanguage, "reason=non-text");
        }
    }

    @Test
    void unsupportedFeedbackLanguageWarnsAndPreservesCorrectionProcessing() {
        for (String rawLanguage : new String[] {"\"fr\"", "\"\"", "\"   \"", "\"es-AR\"", "\"xx-very-long-tag\""}) {
            assertInvalidFeedbackLanguagePreservesCorrection(rawLanguage, "reason=unsupported");
        }
    }

    @Test
    void oversizedFeedbackLanguageWarnsAndPreservesCorrectionProcessing() {
        String oversized17 = "\"" + "a".repeat(17) + "\"";
        String oversized128 = "\"" + "x".repeat(128) + "\"";

        for (String rawLanguage : new String[] {oversized17, oversized128}) {
            assertInvalidFeedbackLanguagePreservesCorrection(rawLanguage, "reason=oversized");
        }
    }

    private static void assertInvalidFeedbackLanguagePreservesCorrection(
            String rawJsonLanguage, String expectedReason) {
        ListAppender<ILoggingEvent> appender = attachWarningAppender();
        try {
            CorrectionFact fact = PracticalCorrectionFacts.readEvent(
                    ATTEMPT, payloadWithLanguage(rawJsonLanguage), ChallengeType.PRACTICAL, completed("85"));

            assertThat(fact.quality()).isEqualByComparingTo("85.00");
            assertThat(fact.criteria()).hasSize(2);
            assertThat(fact.criteria().get(0).feedbackLanguage()).isNull();
            assertThat(fact.criteria().get(1).feedbackLanguage()).isNull();
            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN)
                    .singleElement()
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .asString()
                    .contains("CHALLENGE_CORRECTED_INVALID_FEEDBACK_LANGUAGE")
                    .contains(expectedReason);
        } finally {
            detachAppender(appender);
        }
    }

    private static JsonNode payloadWithLanguage(String rawJsonLanguage) {
        return json("""
                {"feedback_language":%s,
                 "criteria":[
                   {"criterion_id":"tests","weight":70,"score":100,"source":"DETERMINISTIC"},
                   {"criterion_id":"style","weight":30,"score":50,"source":"NON_DETERMINISTIC"}]}
                """.formatted(rawJsonLanguage));
    }

    private static ListAppender<ILoggingEvent> attachWarningAppender() {
        Logger logger = (Logger) LoggerFactory.getLogger(PracticalCorrectionFacts.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private static void detachAppender(ListAppender<ILoggingEvent> appender) {
        Logger logger = (Logger) LoggerFactory.getLogger(PracticalCorrectionFacts.class);
        logger.detachAppender(appender);
    }
}
