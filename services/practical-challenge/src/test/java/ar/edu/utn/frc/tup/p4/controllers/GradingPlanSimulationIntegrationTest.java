package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"springdoc.show-actuator=false", "eureka.client.enabled=false",
        "app.engine.grading.recovery.enabled=false"})
@AutoConfigureMockMvc
class GradingPlanSimulationIntegrationTest {
    private static final String TEACHER = "20000000-0000-4000-8000-0000000000a1";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<String> IDS = List.of("tests", "short_functions", "design", "clarity");
    private static final String DOCUMENT = """
            {"schema_version":1,"language":"JAVA","passing_threshold":70,"items":[
              {"item_id":"tests","source":"DETERMINISTIC","ref_type":"DIMENSION","ref_id":"CORRECTNESS",
               "weight":50,"priority":100,"minimum":60,"configuration":{}},
              {"item_id":"short_functions","source":"DETERMINISTIC","ref_type":"CATALOG_CRITERION",
               "ref_id":"short_functions","weight":20,"priority":50,"minimum":null,"configuration":{"params":{}}},
              {"item_id":"design","source":"NON_DETERMINISTIC","ref_type":"LLM_CRITERION","ref_id":"design",
               "weight":20,"priority":30,"minimum":70,"configuration":{"label":"Design","description":"Assess cohesion."}},
              {"item_id":"clarity","source":"NON_DETERMINISTIC","ref_type":"LLM_CRITERION","ref_id":"clarity",
               "weight":10,"priority":10,"minimum":null,"configuration":{"label":"Clarity","description":"Assess naming."}}
            ],"instruction_sections":[{"section_id":"guidance","title":"Guidance","content":"PRIVATE_PLAN_GUIDANCE"}]}
            """;
    /** Three items without minimums whose weights force the cent reconciliation (33.33 + 33.33 + 33.34). */
    private static final String DRIFT_DOCUMENT = """
            {"schema_version":1,"language":"JAVA","passing_threshold":70,"items":[
              {"item_id":"tests","source":"DETERMINISTIC","ref_type":"DIMENSION","ref_id":"CORRECTNESS",
               "weight":33.33,"priority":100,"minimum":null,"configuration":{}},
              {"item_id":"design","source":"NON_DETERMINISTIC","ref_type":"LLM_CRITERION","ref_id":"design",
               "weight":33.33,"priority":30,"minimum":null,"configuration":{"label":"Design","description":"Assess cohesion."}},
              {"item_id":"clarity","source":"NON_DETERMINISTIC","ref_type":"LLM_CRITERION","ref_id":"clarity",
               "weight":33.34,"priority":10,"minimum":null,"configuration":{"label":"Clarity","description":"Assess naming."}}
            ],"instruction_sections":[{"section_id":"guidance","title":"Guidance","content":"PRIVATE_PLAN_GUIDANCE"}]}
            """;
    /** Tables with a per-challenge column, to prove a simulation leaves that challenge untouched. */
    private static final Map<String, String> SCOPED_TABLES = Map.of("grading_plan_versions", "challenge_id",
            "grading_plan_selections", "challenge_id", "grading_plan_llm_projections", "challenge_id",
            "llm_grading_versions", "practical_challenge_id", "attempts", "practical_challenge_id",
            "llm_grading_inferences", "practical_challenge_id");
    private static final List<String> TABLES = List.of("grading_plan_versions", "grading_plan_items",
            "grading_plan_selections", "grading_plan_attempt_pins", "grading_plan_runs", "grading_plan_run_items",
            "grading_plan_llm_projections", "grading_plan_llm_results", "grading_plan_publications",
            "llm_grading_versions", "llm_grading_prompt_approvals", "llm_grading_inferences", "llm_grading_feedback",
            "attempts");
    @Autowired private MockMvc mvc;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private PracticalChallengeCatalog catalog;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void aPassingCaseReportsTheFullBreakdownAndEchoesTheThreshold() throws Exception {
        var tree = simulate(challenge(), DOCUMENT, cases(scored("pass", "Perfect", 100, 100, 100, 100)));
        assertThat(tree.path("passing_threshold").decimalValue()).isEqualByComparingTo("70");
        var result = tree.at("/cases/0");
        assertThat(result.path("case_id").asText()).isEqualTo("pass");
        assertThat(result.path("label").asText()).isEqualTo("Perfect");
        assertThat(result.path("automatic_grade").decimalValue()).isEqualByComparingTo("100");
        assertThat(result.path("suggested_pass").asBoolean()).isTrue();
        assertThat(result.path("reason").asText()).isEqualTo("PASSED");
        assertThat(result.path("failed_minimum_item_ids")).isEmpty();
        var first = result.at("/items/0");
        assertThat(first.path("item_id").asText()).isEqualTo("tests");
        assertThat(first.path("source").asText()).isEqualTo("DETERMINISTIC");
        assertThat(first.path("state").asText()).isEqualTo("EVALUATED");
        assertThat(first.path("contribution").decimalValue()).isEqualByComparingTo("50");
        assertThat(first.path("exact_contribution").decimalValue()).isEqualByComparingTo("50");
        assertThat(first.path("effective_weight").decimalValue()).isEqualByComparingTo("50");
        assertThat(first.path("minimum").decimalValue()).isEqualByComparingTo("60");
        assertThat(first.path("minimum_met").asBoolean()).isTrue();
        assertThat(result.at("/items/1/minimum_met").isNull()).as("no minimum configured").isTrue();
    }

    @Test
    void aSimulationOfAnOrdinaryChallengeSaysNothingAboutAMandatoryCondition() throws Exception {
        var tree = simulate(challenge(), DOCUMENT, cases(scored("pass", null, 100, 100, 100, 100)));

        assertThat(tree.has("mandatory_condition")).isFalse();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = ChallengeType.class, names = {"BUG_FIXING", "REFACTORING"})
    void aWeightsOnlySimulationOfATypeWithAMandatoryConditionReportsItAsUnverified(ChallengeType kind)
            throws Exception {
        var tree = simulate(challenge(kind, ProgrammingLanguage.JAVA), DOCUMENT,
                cases(scored("perfect", null, 100, 100, 100, 100)));

        assertThat(tree.path("mandatory_condition").asText()).isEqualTo("UNVERIFIED");
        assertThat(tree.at("/cases/0/suggested_pass").asBoolean())
                .as("the weighted result is still shown, but it never claims the condition held").isTrue();
    }

    @Test
    void aGradeExactlyEqualToTheThresholdPasses() throws Exception {
        var result = simulate(challenge(), DOCUMENT, cases(scored("tie", null, 70, 70, 70, 70))).at("/cases/0");
        assertThat(result.path("automatic_grade").decimalValue()).isEqualByComparingTo("70");
        assertThat(result.path("suggested_pass").asBoolean()).isTrue();
        assertThat(result.path("reason").asText()).isEqualTo("PASSED");
        assertThat(result.at("/items/2/minimum_met").asBoolean()).as("a score equal to a minimum meets it").isTrue();
    }

    @Test
    void belowThresholdWithMinimaMetFailsWithItsOwnReason() throws Exception {
        var result = simulate(challenge(), DOCUMENT, cases(scored("low", null, 60, 0, 70, 0))).at("/cases/0");
        assertThat(result.path("automatic_grade").decimalValue()).isEqualByComparingTo("44");
        assertThat(result.path("suggested_pass").asBoolean()).isFalse();
        assertThat(result.path("reason").asText()).isEqualTo("BELOW_THRESHOLD");
        assertThat(result.path("failed_minimum_item_ids")).isEmpty();
    }

    @Test
    void anUnmetMinimumVetoesTheVerdictEvenAboveTheThresholdAndIsReportedPerItem() throws Exception {
        var result = simulate(challenge(), DOCUMENT, cases(scored("veto", null, 59, 100, 100, 100))).at("/cases/0");
        assertThat(result.path("automatic_grade").decimalValue()).isEqualByComparingTo("79.5");
        assertThat(result.path("suggested_pass").asBoolean()).isFalse();
        assertThat(result.path("reason").asText()).isEqualTo("MINIMUM_NOT_MET");
        assertThat(result.path("failed_minimum_item_ids").toString()).isEqualTo("[\"tests\"]");
        assertThat(result.at("/items/0/minimum_met").asBoolean()).isFalse();
        assertThat(result.at("/items/2/minimum_met").asBoolean()).isTrue();
    }

    @Test
    void belowThresholdAndBelowAMinimumReportsBoth() throws Exception {
        var result = simulate(challenge(), DOCUMENT, cases(scored("both", null, 50, 50, 50, 50))).at("/cases/0");
        assertThat(result.path("reason").asText()).isEqualTo("BELOW_THRESHOLD_AND_MINIMUM_NOT_MET");
        assertThat(result.path("failed_minimum_item_ids").toString()).isEqualTo("[\"tests\",\"design\"]");
    }

    @Test
    void notApplicableWeightIsRedistributedAndContributionsSumToTheGrade() throws Exception {
        var result = simulate(challenge(), DOCUMENT, cases(mixed("na", Map.of("short_functions", "NA"),
                Map.of("tests", 80, "design", 100, "clarity", 100)))).at("/cases/0");
        assertThat(result.path("automatic_grade").decimalValue()).isEqualByComparingTo("87.5");
        assertThat(result.path("reason").asText()).isEqualTo("PASSED");
        var skipped = result.at("/items/1");
        assertThat(skipped.path("state").asText()).isEqualTo("NOT_APPLICABLE");
        assertThat(skipped.path("score").isNull()).isTrue();
        assertThat(skipped.path("weight").decimalValue()).isEqualByComparingTo("20");
        assertThat(skipped.path("effective_weight").decimalValue()).isEqualByComparingTo("0");
        assertThat(skipped.path("contribution").decimalValue()).isEqualByComparingTo("0");
        assertThat(result.at("/items/0/effective_weight").decimalValue()).isEqualByComparingTo("62.5");
        assertThat(result.at("/items/2/effective_weight").decimalValue()).isEqualByComparingTo("25");
        assertThat(result.at("/items/3/effective_weight").decimalValue()).isEqualByComparingTo("12.5");
        BigDecimal total = BigDecimal.ZERO;
        for (JsonNode item : result.path("items")) {
            total = total.add(item.path("contribution").decimalValue());
        }
        assertThat(total).isEqualByComparingTo(result.path("automatic_grade").decimalValue());
    }

    @Test
    void aNotApplicableMinimumIsNotEnforced() throws Exception {
        var result = simulate(challenge(), DOCUMENT, cases(mixed("na-min", Map.of("design", "NA"),
                Map.of("tests", 100, "short_functions", 100, "clarity", 100)))).at("/cases/0");
        assertThat(result.path("suggested_pass").asBoolean()).isTrue();
        assertThat(result.at("/items/2/minimum_met").isNull()).isTrue();
        assertThat(result.path("failed_minimum_item_ids")).isEmpty();
    }

    @Test
    void whenEveryItemIsNotApplicableThereIsNoGradeNorVerdictAndNoInventedNumber() throws Exception {
        var result = simulate(challenge(), DOCUMENT, cases(mixed("none", Map.of("tests", "NA",
                "short_functions", "NA", "design", "NA", "clarity", "NA"), Map.of()))).at("/cases/0");
        assertThat(result.path("reason").asText()).isEqualTo("ALL_NOT_APPLICABLE");
        assertThat(result.path("automatic_grade").isNull()).isTrue();
        assertThat(result.path("suggested_pass").isNull()).isTrue();
        assertThat(result.at("/items/0/contribution").isNull()).isTrue();
        assertThat(result.at("/items/0/effective_weight").isNull()).isTrue();
        assertThat(result.path("items")).hasSize(4);
    }

    @Test
    void roundingAndContributionsMatchTheRealCalculatorForAwkwardScores() throws Exception {
        var plan = new GradingPlan(new BigDecimal("70.00"), List.of(
                new GradingPlan.Item("tests", GradingPlan.Source.DETERMINISTIC, new BigDecimal("50.00"), 100, new BigDecimal("60.00")),
                new GradingPlan.Item("short_functions", GradingPlan.Source.DETERMINISTIC, new BigDecimal("20.00"), 50, null),
                new GradingPlan.Item("design", GradingPlan.Source.NON_DETERMINISTIC, new BigDecimal("20.00"), 30, new BigDecimal("70.00")),
                new GradingPlan.Item("clarity", GradingPlan.Source.NON_DETERMINISTIC, new BigDecimal("10.00"), 10, null)));
        var expected = new GradingPlanCalculator().calculate(plan, List.of(
                new GradingPlanItemResult("tests", GradingPlanItemResult.State.EVALUATED, new BigDecimal("33.33")),
                new GradingPlanItemResult("short_functions", GradingPlanItemResult.State.NOT_APPLICABLE, null),
                new GradingPlanItemResult("design", GradingPlanItemResult.State.EVALUATED, new BigDecimal("71")),
                new GradingPlanItemResult("clarity", GradingPlanItemResult.State.EVALUATED, new BigDecimal("89")))).orElseThrow();

        var result = simulate(challenge(), DOCUMENT, cases(mixed("round", Map.of("short_functions", "NA"),
                Map.of("tests", new BigDecimal("33.33"), "design", 71, "clarity", 89)))).at("/cases/0");

        assertThat(result.path("automatic_grade").decimalValue()).isEqualByComparingTo(expected.automaticGrade());
        assertThat(result.path("suggested_pass").asBoolean()).isEqualTo(expected.suggestedPass());
        for (int index = 0; index < 4; index++) {
            var item = result.at("/items/" + index);
            assertThat(item.path("contribution").decimalValue()).isEqualByComparingTo(expected.items().get(index).contribution());
            assertThat(item.path("exact_contribution").decimalValue())
                    .isEqualByComparingTo(expected.items().get(index).exactContribution());
            assertThat(item.path("effective_weight").decimalValue())
                    .isEqualByComparingTo(expected.items().get(index).effectiveWeight());
        }
    }

    @Test
    void theCentLostByTruncationGoesToTheLargestRemainderAndTiesGoToTheLowestItemId() throws Exception {
        String challenge = challenge();
        var result = simulate(challenge, DRIFT_DOCUMENT, cases(rawCase("drift", all3(50, 50, 50)))).at("/cases/0");

        // Exact: 16.665 + 16.665 + 16.670 = 50.000. Truncated: 16.66 + 16.66 + 16.67 = 49.99, so one cent is missing.
        // "design" and "tests" tie on the 0.005 remainder, so the lowest item id ("design") receives the cent.
        assertThat(result.path("automatic_grade").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(result.at("/items/0/item_id").asText()).isEqualTo("tests");
        assertThat(result.at("/items/0/exact_contribution").decimalValue()).isEqualByComparingTo("16.665");
        assertThat(result.at("/items/0/contribution").decimalValue()).isEqualByComparingTo("16.66");
        assertThat(result.at("/items/1/item_id").asText()).isEqualTo("design");
        assertThat(result.at("/items/1/exact_contribution").decimalValue()).isEqualByComparingTo("16.665");
        assertThat(result.at("/items/1/contribution").decimalValue()).isEqualByComparingTo("16.67");
        assertThat(result.at("/items/2/exact_contribution").decimalValue()).isEqualByComparingTo("16.67");
        assertThat(result.at("/items/2/contribution").decimalValue()).isEqualByComparingTo("16.67");
        assertThat(result.at("/items/0/effective_weight").decimalValue()).isEqualByComparingTo("33.33");
        BigDecimal total = BigDecimal.ZERO;
        for (JsonNode item : result.path("items")) {
            total = total.add(item.path("contribution").decimalValue());
        }
        assertThat(total).isEqualByComparingTo("50.00");
        assertThat(result.path("suggested_pass").asBoolean()).isFalse();
        assertThat(result.path("reason").asText()).isEqualTo("BELOW_THRESHOLD");
    }

    @Test
    void theGradeIsRoundedHalfUpToTwoDecimalsBeforeItIsComparedWithTheThreshold() throws Exception {
        // tests 70 * 50% = 35, short_functions 69.975 * 20% = 13.995, design 70 * 20% = 14, clarity 70 * 10% = 7.
        var up = simulate(challenge(), DOCUMENT, cases(scoredRaw("up", "70", "69.975", "70", "70"))).at("/cases/0");
        assertThat(up.path("automatic_grade").decimalValue()).isEqualByComparingTo("70.00");
        assertThat(up.path("suggested_pass").asBoolean()).as("69.995 rounds to 70.00 and 70.00 >= 70").isTrue();
        assertThat(up.path("reason").asText()).isEqualTo("PASSED");
        assertThat(up.at("/items/1/exact_contribution").decimalValue()).isEqualByComparingTo("13.995");
        assertThat(up.at("/items/1/contribution").decimalValue()).as("the lost cent goes here").isEqualByComparingTo("14.00");

        var down = simulate(challenge(), DOCUMENT, cases(scoredRaw("down", "70", "69.97", "70", "70"))).at("/cases/0");
        assertThat(down.path("automatic_grade").decimalValue()).isEqualByComparingTo("69.99");
        assertThat(down.path("suggested_pass").asBoolean()).isFalse();
        assertThat(down.path("reason").asText()).isEqualTo("BELOW_THRESHOLD");
        assertThat(down.at("/items/1/exact_contribution").decimalValue()).isEqualByComparingTo("13.994");
        assertThat(down.at("/items/1/contribution").decimalValue()).isEqualByComparingTo("13.99");
    }

    @Test
    void aMinimumIsComparedOnTheRawScoreNotOnARoundedValue() throws Exception {
        var result = simulate(challenge(), DOCUMENT, cases(scoredRaw("raw", "59.999", "100", "100", "100"))).at("/cases/0");
        // 59.999 * 50% = 29.9995; 29.9995 + 50 = 79.9995, which rounds HALF_UP to 80.00 and clears the threshold.
        assertThat(result.path("automatic_grade").decimalValue()).isEqualByComparingTo("80.00");
        assertThat(result.at("/items/0/minimum_met").asBoolean()).as("59.999 < 60 even though it displays as 60.00")
                .isFalse();
        assertThat(result.path("suggested_pass").asBoolean()).isFalse();
        assertThat(result.path("reason").asText()).isEqualTo("MINIMUM_NOT_MET");
        assertThat(result.path("failed_minimum_item_ids").toString()).isEqualTo("[\"tests\"]");
    }

    @Test
    void severalCasesInOneRequestKeepTheirOrderAndIdentity() throws Exception {
        var tree = simulate(challenge(), DOCUMENT, cases(scored("a", null, 100, 100, 100, 100),
                scored("b", null, 0, 0, 0, 0), scored("c", null, 70, 70, 70, 70)));
        assertThat(tree.path("cases")).hasSize(3);
        assertThat(IntStream.range(0, 3).mapToObj(index -> tree.at("/cases/" + index + "/case_id").asText())
                .collect(Collectors.toList())).containsExactly("a", "b", "c");
        assertThat(tree.at("/cases/1/automatic_grade").decimalValue()).isEqualByComparingTo("0");
        assertThat(tree.at("/cases/1/suggested_pass").asBoolean()).isFalse();
    }

    @Test
    void simulatingWritesNothingAtAll() throws Exception {
        String challenge = challenge();
        mvc.perform(put(plan(challenge)).headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expected_candidate_version_id\":null,\"document\":" + DOCUMENT + "}")).andExpect(status().isOk());
        Map<String, Integer> before = counts();
        Map<String, Integer> scopedBefore = scopedCounts(challenge);
        UUID llmVersion = challenges.findById(challenge).orElseThrow().getLlmGradingVersionId();
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_versions where challenge_id=?",
                Integer.class, challenge)).isEqualTo(1);

        simulate(challenge, DOCUMENT, cases(scored("a", null, 100, 100, 100, 100), scored("b", null, 1, 2, 3, 4)));
        simulate(challenge, DOCUMENT.replace("\"priority\":30", "\"priority\":31"), cases(scored("a", null, 1, 1, 1, 1)));
        simulate(challenge, DOCUMENT, cases(scored("a", null, 100, 100, 100, 100)).replace("\"score\":100", "\"score\":101"),
                400);

        assertThat(counts()).isEqualTo(before);
        assertThat(scopedCounts(challenge)).isEqualTo(scopedBefore);
        assertThat(scopedBefore.get("grading_plan_versions")).isEqualTo(1);
        assertThat(challenges.findById(challenge).orElseThrow().getLlmGradingVersionId()).isEqualTo(llmVersion);
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_selections where challenge_id=?",
                Integer.class, challenge)).isEqualTo(1);
    }

    @Test
    void simulatingForAChallengeWithNoSavedPlanCreatesNoPlanRows() throws Exception {
        String challenge = challenge();
        Map<String, Integer> before = counts();
        simulate(challenge, DOCUMENT, cases(scored("a", null, 100, 100, 100, 100)));
        assertThat(counts()).isEqualTo(before);
        assertThat(scopedCounts(challenge)).allSatisfy((table, count) -> assertThat(count).as(table).isZero());
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_selections where challenge_id=?",
                Integer.class, challenge)).isZero();
    }

    @Test
    void caseErrorsAreFieldLevelAndNameTheExactPath() throws Exception {
        String challenge = challenge();
        assertField(challenge, cases(caseJson("c", Map.of("tests", 100, "short_functions", 100, "design", 100, "ghost", 1))),
                "cases[0].items[3].item_id", "VALIDATION_INVALID_VALUE");
        assertField(challenge, cases(caseJson("c", Map.of("tests", 100, "design", 100, "clarity", 100))),
                "cases[0].items", "VALIDATION_REQUIRED");
        assertField(challenge, cases(rawCase("c", "{\"item_id\":\"tests\",\"state\":\"EVALUATED\",\"score\":1},"
                        + "{\"item_id\":\"tests\",\"state\":\"EVALUATED\",\"score\":1}")),
                "cases[0].items[1].item_id", "VALIDATION_DUPLICATE");
        assertField(challenge, cases(scored("c", null, 100, 100, 101, 100)),
                "cases[0].items[2].score", "VALIDATION_OUT_OF_RANGE");
        assertField(challenge, cases(scored("c", null, 100, 100, -1, 100)),
                "cases[0].items[2].score", "VALIDATION_OUT_OF_RANGE");
        assertField(challenge, cases(rawCase("c", all("{\"item_id\":\"tests\",\"state\":\"NOT_APPLICABLE\",\"score\":10}",
                        "tests"))), "cases[0].items[0].score", "VALIDATION_INVALID_VALUE");
        assertField(challenge, cases(rawCase("c", all("{\"item_id\":\"tests\",\"state\":\"EVALUATED\"}", "tests"))),
                "cases[0].items[0].score", "VALIDATION_REQUIRED");
        assertField(challenge, cases(scored("c", null, 100, 100, 70.5, 100)),
                "cases[0].items[2].score", "VALIDATION_INVALID_VALUE");
        assertField(challenge, cases(scored("dup", null, 1, 1, 1, 1), scored("dup", null, 1, 1, 1, 1)),
                "cases[1].case_id", "VALIDATION_DUPLICATE");
    }

    @Test
    void fractionalDeterministicScoresAreEchoedAndWeightedExactly() throws Exception {
        var result = simulate(challenge(), DOCUMENT, cases(scored("frac", null, 70.5, 80.25, 70, 90))).at("/cases/0");
        assertThat(result.at("/items/0/score").decimalValue()).isEqualByComparingTo("70.5");
        assertThat(result.at("/items/1/score").decimalValue()).isEqualByComparingTo("80.25");
        // 70.5 * 50% + 80.25 * 20% + 70 * 20% + 90 * 10% = 35.25 + 16.05 + 14 + 9
        assertThat(result.at("/items/0/contribution").decimalValue()).isEqualByComparingTo("35.25");
        assertThat(result.at("/items/1/contribution").decimalValue()).isEqualByComparingTo("16.05");
        assertThat(result.at("/items/2/contribution").decimalValue()).isEqualByComparingTo("14.00");
        assertThat(result.at("/items/3/contribution").decimalValue()).isEqualByComparingTo("9.00");
        assertThat(result.path("automatic_grade").decimalValue()).isEqualByComparingTo("74.30");
        assertThat(result.path("suggested_pass").asBoolean()).isTrue();
    }

    @Test
    void anUnsupportedStateIsRejected() throws Exception {
        String body = cases(rawCase("c", all("{\"item_id\":\"tests\",\"state\":\"RUNNING\",\"score\":1}", "tests")));
        var response = mvc.perform(post(route(challenge())).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(request(DOCUMENT, body))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(JSON.readTree(response.getContentAsString()).path("code").asText()).isEqualTo("BAD_REQUEST");
    }

    @Test
    void beanValidationNamesTheExactPathAndCodeOfEveryRequestConstraint() throws Exception {
        // Bean Validation paths come from the shared ValidationErrors mechanism, which reports the Java property
        // name ("caseId"), unlike the service-level case errors that use the wire name ("case_id").
        String challenge = challenge();
        assertField(challenge, cases(rawCase("c", all("{\"item_id\":\"tests\",\"score\":1}", "tests"))),
                "cases[0].items[0].state", "VALIDATION_REQUIRED");
        assertField(challenge, cases(rawCase(" ", all("{\"item_id\":\"tests\",\"state\":\"EVALUATED\",\"score\":1}",
                "tests"))), "cases[0].caseId", "VALIDATION_REQUIRED");
        assertField(challenge, cases(scored("x".repeat(65), null, 1, 1, 1, 1)), "cases[0].caseId", "VALIDATION_TOO_LONG");
        assertField(challenge, cases(scored("c", "x".repeat(161), 1, 1, 1, 1)), "cases[0].label", "VALIDATION_TOO_LONG");
        assertField(challenge, cases(scoredRaw("c", "33.1234567890123", "1", "1", "1")), "cases[0].items[0].score",
                "VALIDATION_INVALID_VALUE");
        var boundary = simulate(challenge, DOCUMENT, cases(scoredRaw("c", "33.123456789012", "1", "1", "1")));
        assertThat(boundary.at("/cases/0/items/0/score").decimalValue()).as("12 decimals is the allowed maximum")
                .isEqualByComparingTo("33.123456789012");
    }

    @Test
    void aChallengeThatCannotHostAGradingPlanIsRejectedLikeTheSavePath() throws Exception {
        String challenge = challenge(ChallengeType.SOKOBAN_CODE_GATES, ProgrammingLanguage.JAVA);
        String saved = mvc.perform(put(plan(challenge)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expected_candidate_version_id\":null,\"document\":" + DOCUMENT + "}"))
                .andReturn().getResponse().getContentAsString();
        var simulated = mvc.perform(post(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(request(DOCUMENT, cases(scored("c", null, 1, 1, 1, 1)))))
                .andReturn().getResponse();
        assertThat(simulated.getStatus()).isEqualTo(400);
        assertThat(JSON.readTree(simulated.getContentAsString()).path("code").asText())
                .isEqualTo("PRACTICAL_EVALUATION_RUBRIC_INVALID");
        assertThat(strip(simulated.getContentAsString())).isEqualTo(strip(saved));
    }

    @Test
    void aLanguageNoEnumValueCarriesIsAnswered422ExactlyLikeTheSavePath() throws Exception {
        String challenge = challenge();
        String document = DOCUMENT.replace("\"language\":\"JAVA\"", "\"language\":\"COBOL\"");
        var saved = mvc.perform(put(plan(challenge)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expected_candidate_version_id\":null,\"document\":" + document + "}"))
                .andReturn().getResponse();
        var simulated = mvc.perform(post(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(request(document, cases(scored("c", null, 1, 1, 1, 1)))))
                .andReturn().getResponse();
        assertThat(saved.getStatus()).isEqualTo(422);
        assertThat(simulated.getStatus()).isEqualTo(422);
        assertThat(strip(simulated.getContentAsString())).isEqualTo(strip(saved.getContentAsString()));
    }

    @Test
    void emptyAndOversizedCaseListsFailBeanValidation() throws Exception {
        String challenge = challenge();
        assertField(challenge, "[]", "cases", "VALIDATION_TOO_SHORT");
        var many = new ArrayList<String>();
        for (int index = 0; index < 21; index++) {
            many.add(scored("c" + index, null, 1, 1, 1, 1));
        }
        assertField(challenge, "[" + String.join(",", many) + "]", "cases", "VALIDATION_TOO_LONG");
        var allowed = new ArrayList<String>();
        for (int index = 0; index < 20; index++) {
            allowed.add(scored("c" + index, null, 1, 1, 1, 1));
        }
        assertThat(simulate(challenge, DOCUMENT, "[" + String.join(",", allowed) + "]").path("cases")).hasSize(20);
    }

    @Test
    void anInvalidDocumentIsRejectedExactlyLikeTheSavePath() throws Exception {
        String challenge = challenge();
        for (String document : List.of(DOCUMENT.replace("\"weight\":10", "\"weight\":11"),
                DOCUMENT.replace("\"ref_id\":\"short_functions\"", "\"ref_id\":\"unknown\""),
                DOCUMENT.replace("\"priority\":30", "\"priority\":0"),
                DOCUMENT.replace("\"language\":\"JAVA\"", "\"language\":\"SQL\""))) {
            String saved = mvc.perform(put(plan(challenge)).headers(user(TEACHER, "PROFESSOR"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"expected_candidate_version_id\":null,\"document\":" + document + "}"))
                    .andReturn().getResponse().getContentAsString();
            var simulated = mvc.perform(post(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(request(document, cases(scored("c", null, 1, 1, 1, 1)))))
                    .andReturn().getResponse();
            assertThat(simulated.getStatus()).isEqualTo(400);
            assertThat(strip(simulated.getContentAsString())).isEqualTo(strip(saved));
            assertThat(simulated.getContentAsString()).doesNotContain("PRIVATE_PLAN_GUIDANCE");
        }
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_versions where challenge_id=?",
                Integer.class, challenge)).isZero();
    }

    @Test
    void requiresAuthenticationProfessorRoleAndCreator() throws Exception {
        String challenge = challenge();
        String body = request(DOCUMENT, cases(scored("c", null, 1, 1, 1, 1)));
        mvc.perform(post(route(challenge)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(route(challenge)).headers(user("10000000-0000-4000-8000-0000000000a2", "STUDENT")).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isForbidden());
        mvc.perform(post(route(challenge)).headers(user("20000000-0000-4000-8000-0000000000a3", "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isNotFound());
        mvc.perform(post(route(UUID.randomUUID().toString())).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(post(route(challenge)).headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    private void assertField(String challenge, String casesJson, String field, String code) throws Exception {
        var response = mvc.perform(post(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(request(DOCUMENT, casesJson))).andReturn().getResponse();
        assertThat(response.getStatus()).as(casesJson).isEqualTo(400);
        var tree = JSON.readTree(response.getContentAsString());
        assertThat(tree.path("code").asText()).isEqualTo("VALIDATION_ERROR");
        boolean found = false;
        for (JsonNode error : tree.path("errors")) {
            found |= field.equals(error.path("field").asText()) && code.equals(error.path("code").asText());
        }
        assertThat(found).as("%s %s in %s", field, code, tree.path("errors")).isTrue();
    }

    private JsonNode simulate(String challenge, String document, String casesJson) throws Exception {
        return simulate(challenge, document, casesJson, 200);
    }

    private JsonNode simulate(String challenge, String document, String casesJson, int expected) throws Exception {
        var response = mvc.perform(post(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(request(document, casesJson))).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expected);
        return JSON.readTree(response.getContentAsString());
    }

    private Map<String, Integer> counts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        TABLES.forEach(table -> counts.put(table, jdbc.queryForObject("select count(*) from " + table, Integer.class)));
        return counts;
    }

    private Map<String, Integer> scopedCounts(String challenge) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        new java.util.TreeMap<>(SCOPED_TABLES).forEach((table, column) -> counts.put(table,
                jdbc.queryForObject("select count(*) from " + table + " where " + column + "=?", Integer.class, challenge)));
        return counts;
    }

    private static String strip(String problem) {
        var tree = (tools.jackson.databind.node.ObjectNode) JSON.readTree(problem);
        tree.remove("instance");
        tree.remove("timestamp");
        tree.remove("trace_id");
        return tree.toString();
    }

    private static String request(String document, String casesJson) {
        return "{\"document\":" + document + ",\"cases\":" + casesJson + "}";
    }

    private static String cases(String... cases) {
        return "[" + String.join(",", cases) + "]";
    }

    private static String scored(String id, String label, Number tests, Number shortFunctions, Number design, Number clarity) {
        return caseJson(id, label, Map.of("tests", tests, "short_functions", shortFunctions, "design", design,
                "clarity", clarity));
    }

    /** Scores as literal JSON numbers, so decimal text is sent exactly as written. */
    private static String scoredRaw(String id, String tests, String shortFunctions, String design, String clarity) {
        return rawCase(id, "{\"item_id\":\"tests\",\"state\":\"EVALUATED\",\"score\":" + tests + "},"
                + "{\"item_id\":\"short_functions\",\"state\":\"EVALUATED\",\"score\":" + shortFunctions + "},"
                + "{\"item_id\":\"design\",\"state\":\"EVALUATED\",\"score\":" + design + "},"
                + "{\"item_id\":\"clarity\",\"state\":\"EVALUATED\",\"score\":" + clarity + "}");
    }

    private static String all3(int tests, int design, int clarity) {
        return "{\"item_id\":\"tests\",\"state\":\"EVALUATED\",\"score\":" + tests + "},"
                + "{\"item_id\":\"design\",\"state\":\"EVALUATED\",\"score\":" + design + "},"
                + "{\"item_id\":\"clarity\",\"state\":\"EVALUATED\",\"score\":" + clarity + "}";
    }

    private static String caseJson(String id, Map<String, ?> scores) {
        return caseJson(id, null, scores);
    }

    private static String caseJson(String id, String label, Map<String, ?> scores) {
        var items = new ArrayList<String>();
        scores.forEach((item, score) -> items.add("{\"item_id\":\"" + item + "\",\"state\":\"EVALUATED\",\"score\":" + score + "}"));
        return rawCase(id, label, String.join(",", sortedLikePlan(items)));
    }

    private static List<String> sortedLikePlan(List<String> items) {
        var ordered = new ArrayList<>(items);
        ordered.sort((left, right) -> Integer.compare(position(left), position(right)));
        return ordered;
    }

    private static int position(String item) {
        for (int index = 0; index < IDS.size(); index++) {
            if (item.contains("\"" + IDS.get(index) + "\"")) {
                return index;
            }
        }
        return IDS.size();
    }

    private static String mixed(String id, Map<String, String> notApplicable, Map<String, ?> scores) {
        var items = new ArrayList<String>();
        for (String item : IDS) {
            if (notApplicable.containsKey(item)) {
                items.add("{\"item_id\":\"" + item + "\",\"state\":\"NOT_APPLICABLE\"}");
            } else {
                items.add("{\"item_id\":\"" + item + "\",\"state\":\"EVALUATED\",\"score\":" + scores.get(item) + "}");
            }
        }
        return rawCase(id, null, String.join(",", items));
    }

    /** One explicit entry for {@code only} and a valid EVALUATED entry for every other plan item. */
    private static String all(String explicit, String only) {
        var items = new ArrayList<String>();
        for (String item : IDS) {
            items.add(item.equals(only) ? explicit : "{\"item_id\":\"" + item + "\",\"state\":\"EVALUATED\",\"score\":50}");
        }
        return String.join(",", items);
    }

    private static String rawCase(String id, String items) {
        return rawCase(id, null, items);
    }

    private static String rawCase(String id, String label, String items) {
        return "{\"case_id\":\"" + id + "\"" + (label == null ? "" : ",\"label\":\"" + label + "\"")
                + ",\"items\":[" + items + "]}";
    }

    private String challenge() {
        return challenge(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);
    }

    private String challenge(ChallengeType kind, ProgrammingLanguage language) {
        var type = catalog.resolveType(kind, language);
        return challenges.saveAndFlush(PracticalChallengeEntity.builder().id(UUID.randomUUID().toString())
                .challengeType(type).userCreatorId(TEACHER).statement("Solve the exercise.")
                .organizationId(UUID.fromString("20000000-0000-4000-8000-0000000000b1"))
                .repositoryUrl("local://grading-plan-simulation-fixture").versionCommitSha("a".repeat(40))
                .creationDatetime(Instant.now()).version(1).build()).getId();
    }

    private static String route(String challenge) {
        return plan(challenge) + "/simulations";
    }

    private static String plan(String challenge) {
        return "/api/practical-challenge/challenges/" + challenge + "/grading-plan";
    }

    private static HttpHeaders user(String identity, String role) {
        var headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, identity);
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "20000000-0000-4000-8000-0000000000b1");
        return headers;
    }
}
