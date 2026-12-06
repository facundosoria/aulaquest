package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.model.Category;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Validates criterion parameters against their typed spec: defaults fill the gaps, bad values are reported
 * with a located path and a stable code instead of throwing.
 */
class ParamValidatorTest {

    private static final String PATH = "criteria.items[0].params";

    private final ParamValidator validator = new ParamValidator();

    private final CriterionDescriptor descriptor = new CriterionDescriptor("demo", "Demo", "Demo criterion",
            Category.FUNCTIONS, Importance.values()[0],
            List.of(ParamSpec.integer("max_lines", "Max lines", "help", 1, 100, 20),
                    ParamSpec.bool("strict", "Strict", "help", false),
                    ParamSpec.text("label", "Label", "help", "x", 5, "none"),
                    ParamSpec.choice("mode", "Mode", "help", List.of("fast", "slow"), "fast"),
                    ParamSpec.list("tags", "Tags", "help", "t", 2, List.of())),
            List.of());

    private Map<String, Object> run(Map<String, Object> raw, Issues issues) {
        return validator.validate(descriptor, raw, PATH, issues);
    }

    @Test
    void missingParametersFallBackToDefaults() {
        Issues issues = new Issues();

        Map<String, Object> result = run(null, issues);

        assertThat(issues.hasErrors()).isFalse();
        assertThat(result).containsEntry("max_lines", 20).containsEntry("strict", false)
                .containsEntry("label", "none").containsEntry("mode", "fast").containsEntry("tags", List.of());
    }

    @Test
    void validValuesAreKept() {
        Issues issues = new Issues();

        Map<String, Object> result = run(Map.of("max_lines", 30, "strict", true, "mode", "slow",
                "tags", List.of("a", "b")), issues);

        assertThat(issues.hasErrors()).isFalse();
        assertThat(result).containsEntry("max_lines", 30).containsEntry("strict", true)
                .containsEntry("mode", "slow").containsEntry("tags", List.of("a", "b"));
    }

    @Test
    void wholeDecimalIsAcceptedAsInteger() {
        Issues issues = new Issues();

        Map<String, Object> result = run(Map.of("max_lines", 30.0), issues);

        assertThat(issues.hasErrors()).isFalse();
        assertThat(result).containsEntry("max_lines", 30);
    }

    @Test
    void fractionalNumberIsNotAnInteger() {
        Issues issues = new Issues();

        Map<String, Object> result = run(Map.of("max_lines", 30.5), issues);

        assertThat(issues.errors()).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo(IssueCode.INVALID_TYPE);
            assertThat(issue.path()).isEqualTo(PATH + ".max_lines");
        });
        assertThat(result).containsEntry("max_lines", 20);
    }

    @Test
    void integerOutsideLimitsReportsTheLimits() {
        Issues issues = new Issues();

        run(Map.of("max_lines", 101), issues);

        assertThat(issues.errors()).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo(IssueCode.OUT_OF_RANGE);
            assertThat(issue.params()).containsEntry("min", BigDecimal.valueOf(1))
                    .containsEntry("max", BigDecimal.valueOf(100));
        });
    }

    @Test
    void integerRejectsAString() {
        Issues issues = new Issues();

        run(Map.of("max_lines", "30"), issues);

        assertThat(issues.errors()).extracting(FieldIssue::code).containsExactly(IssueCode.INVALID_TYPE);
    }

    @Test
    void booleanRejectsNonBooleans() {
        Issues issues = new Issues();

        run(Map.of("strict", "true"), issues);

        assertThat(issues.errors()).extracting(FieldIssue::code).containsExactly(IssueCode.INVALID_TYPE);
    }

    @Test
    void textLongerThanTheLimitIsOutOfRange() {
        Issues issues = new Issues();

        run(Map.of("label", "toolong"), issues);

        assertThat(issues.errors()).extracting(FieldIssue::code).containsExactly(IssueCode.OUT_OF_RANGE);
    }

    @Test
    void choiceRejectsValuesOutsideTheAllowedList() {
        Issues issues = new Issues();

        run(Map.of("mode", "turbo"), issues);

        assertThat(issues.errors()).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo(IssueCode.UNKNOWN_VALUE);
            assertThat(issue.params()).containsEntry("allowed", List.of("fast", "slow"));
        });
    }

    @Test
    void listWithTooManyItemsIsOutOfRange() {
        Issues issues = new Issues();

        run(Map.of("tags", List.of("a", "b", "c")), issues);

        assertThat(issues.errors()).extracting(FieldIssue::code).containsExactly(IssueCode.OUT_OF_RANGE);
    }

    @Test
    void listRejectsNonListsAndNonTextItems() {
        Issues notAList = new Issues();
        run(Map.of("tags", "a"), notAList);
        assertThat(notAList.errors()).extracting(FieldIssue::code).containsExactly(IssueCode.INVALID_TYPE);

        Issues badItem = new Issues();
        run(Map.of("tags", List.of(1)), badItem);
        assertThat(badItem.errors()).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo(IssueCode.INVALID_TYPE);
            assertThat(issue.path()).isEqualTo(PATH + ".tags[0]");
        });
    }

    @Test
    void nullValueIsAnErrorAndKeepsTheDefault() {
        Issues issues = new Issues();
        Map<String, Object> raw = new HashMap<>();
        raw.put("max_lines", null);

        Map<String, Object> result = run(raw, issues);

        assertThat(issues.errors()).extracting(FieldIssue::code).containsExactly(IssueCode.INVALID_TYPE);
        assertThat(result).containsEntry("max_lines", 20);
    }

    @Test
    void unknownParametersAreReportedWithTheAllowedIds() {
        Issues issues = new Issues();

        run(Map.of("bogus", 1), issues);

        assertThat(issues.errors()).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo(IssueCode.UNKNOWN_PARAM);
            assertThat(issue.path()).isEqualTo(PATH + ".bogus");
            assertThat(issue.params().get("allowed")).asList()
                    .containsExactly("max_lines", "strict", "label", "mode", "tags");
        });
    }
}
