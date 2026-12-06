package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.check.AdapterCheck;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.check.LanguageAdapter;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.Category;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Validation and normalization of rubric documents: good and bad ones, the paths of the errors,
 * the effective weights and the round trip through YAML.
 */
class RubricValidatorTest {

    private static final String JAVA_ONLY = """
            schema_version: 1
            language: JAVA
            base:
              weights: {correctness: 50, performance: 0, complexity: 10, style: 10}
            criteria:
              block_weight: 30
              items:
                - criterion_id: project_structure
                  importance: HIGH
                  params: {required_files: ["README.md"], forbidden_files: ["target/"]}
                - criterion_id: java_only
                  importance: LOW
                - criterion_id: js_only
                  exact_weight: 20
            """;

    private RubricValidator validator;
    private RubricCodec codec;

    @BeforeEach
    void setUp() {
        List<CriterionCheck> checks = new ArrayList<>();
        checks.add(new CriteriaConfiguration().projectStructureCriterion());
        checks.add(fake("java_only", Importance.MEDIUM, ProgrammingLanguage.JAVA, Applicability.APPLICABLE));
        checks.add(fake("js_only", Importance.MEDIUM, ProgrammingLanguage.JAVASCRIPT, Applicability.PARTIAL));
        validator = new RubricValidator(new CriteriaCatalog(checks), new StaticAnalyzerRegistry(),
                new ToolchainRegistry(List.of(new JavaToolchainModule(), new JavaScriptToolchainModule())));
        codec = new RubricCodec();
    }

    @Test
    void aGoodRubricIsNormalizedWithTheEffectiveWeights() {
        ValidationOutcome outcome = validate(JAVA_ONLY, RubricCodec.Format.YAML);

        assertThat(outcome.errors()).isEmpty();
        NormalizedRubric.EffectiveWeights weights = outcome.rubric().effective();
        assertThat(weights.dimensions().get("correctness")).isEqualByComparingTo("50.00");
        assertThat(weights.dimensions().get("custom_criteria")).isEqualByComparingTo("30.00");
        assertThat(weights.dimensions().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("100.00");
        // js_only does not apply to Java, java_only gets the rest of the block next to the 20% exact weight.
        assertThat(weights.items()).extracting(NormalizedRubric.ItemWeight::criterionId)
                .containsExactly("project_structure", "java_only", "js_only");
        assertThat(weights.items().get(2).weightInBlock()).isEqualByComparingTo("0.00");
        assertThat(weights.items().get(0).weightInBlock()).isEqualByComparingTo("75.00");
        assertThat(weights.items().get(1).weightInBlock()).isEqualByComparingTo("25.00");
        assertThat(weights.items().get(0).weightOfTotal()).isEqualByComparingTo("22.50");
        assertThat(outcome.warnings()).extracting(FieldIssue::code).containsExactly(IssueCode.CRITERION_NOT_APPLICABLE);
    }

    @Test
    void defaultsAreFilledInTheNormalizedDocument() {
        RubricDocument document = validate(JAVA_ONLY, RubricCodec.Format.YAML).rubric().document();

        assertThat(document.criteria().pendingPolicy().name()).isEqualTo("HOLD");
        assertThat(document.criteria().items().get(1).params()).isEmpty();
        assertThat(document.criteria().items().get(0).params()).containsEntry("required_files", List.of("README.md"));
        assertThat(document.base().styleChecks()).containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");
    }

    @Test
    void anArmedYamlSurvivesAnExportAndAnImport() {
        RubricDocument document = validate(JAVA_ONLY, RubricCodec.Format.YAML).rubric().document();

        String yaml = codec.toYaml(document);
        ValidationOutcome again = validate(yaml, RubricCodec.Format.YAML);

        assertThat(again.errors()).isEmpty();
        assertThat(again.rubric().document()).isEqualTo(document);
        assertThat(again.rubric().effective()).isEqualTo(validate(JAVA_ONLY, RubricCodec.Format.YAML)
                .rubric().effective());
    }

    @Test
    void theSameRubricInJsonAndYamlIsTheSameRubric() {
        RubricDocument document = validate(JAVA_ONLY, RubricCodec.Format.YAML).rubric().document();
        String json = toJson(codec.toTree(document));

        assertThat(validate(json, RubricCodec.Format.JSON).rubric().document()).isEqualTo(document);
    }

    @Test
    void theErrorsCarryThePathOfTheField() {
        String bad = JAVA_ONLY.replace("block_weight: 30", "block_weight: 40")
                .replace("criterion_id: java_only", "criterion_id: made_up")
                .replace("required_files: [\"README.md\"]", "required_files: [\"README.md\"], colour: 3");

        ValidationOutcome outcome = validate(bad, RubricCodec.Format.YAML);

        assertThat(outcome.valid()).isFalse();
        assertThat(outcome.errors()).extracting(FieldIssue::path)
                .contains("base.weights", "criteria.items[1].criterion_id", "criteria.items[0].params.colour");
        FieldIssue unknown = outcome.errors().stream().filter(issue -> issue.code() == IssueCode.UNKNOWN_CRITERION)
                .findFirst().orElseThrow();
        assertThat(unknown.params().get("available")).isEqualTo(List.of("java_only", "js_only", "project_structure"));
        FieldIssue total = outcome.errors().stream().filter(issue -> issue.code() == IssueCode.WEIGHTS_TOTAL)
                .findFirst().orElseThrow();
        assertThat(total.params()).containsEntry("actual", 110).containsEntry("expected", 100);
    }

    @Test
    void aParameterOutOfItsRangeOrOfTheWrongTypeIsRejected() {
        String bad = JAVA_ONLY.replace("params: {required_files: [\"README.md\"], forbidden_files: [\"target/\"]}",
                "params: {required_files: 7, forbidden_files: [\"" + "x".repeat(250) + "\"]}");

        ValidationOutcome outcome = validate(bad, RubricCodec.Format.YAML);

        assertThat(outcome.errors()).extracting(FieldIssue::path)
                .contains("criteria.items[0].params.required_files", "criteria.items[0].params.forbidden_files[0]");
    }

    @Test
    void anUnusableGlobIsRejectedByTheCriterion() {
        String bad = JAVA_ONLY.replace("forbidden_files: [\"target/\"]", "forbidden_files: [\"*/*/*/*/*/*/*/*/*/*\"]");

        ValidationOutcome outcome = validate(bad, RubricCodec.Format.YAML);

        assertThat(outcome.errors()).extracting(FieldIssue::code).contains(IssueCode.INVALID_PARAM);
    }

    @Test
    void importanceAndExactWeightCannotBeUsedTogetherNorLeaveNothingForTheRest() {
        ValidationOutcome both = validate(JAVA_ONLY.replace("importance: HIGH", "importance: HIGH\n      exact_weight: 10"),
                RubricCodec.Format.YAML);
        ValidationOutcome greedy = validate(JAVA_ONLY.replace("exact_weight: 20\n", "exact_weight: 100\n"),
                RubricCodec.Format.YAML);

        assertThat(both.errors()).extracting(FieldIssue::code).contains(IssueCode.WEIGHT_CONFLICT);
        assertThat(greedy.errors()).extracting(FieldIssue::code).contains(IssueCode.WEIGHT_CONFLICT);
    }

    @Test
    void weightOnADimensionTheLanguageCannotProduceIsRejected() {
        String javascript = """
                schema_version: 1
                language: JAVASCRIPT
                base:
                  weights: {correctness: 70, performance: 0, complexity: 30, style: 0}
                """;

        ValidationOutcome outcome = validate(javascript, RubricCodec.Format.YAML);

        assertThat(outcome.errors()).extracting(FieldIssue::path).contains("base.weights.complexity");
        assertThat(outcome.errors()).extracting(FieldIssue::code).contains(IssueCode.DIMENSION_NOT_APPLICABLE);
    }

    @Test
    void aJavaScriptRefactoringDocumentUsesTheRefactoringCatalog() {
        validator.setRefactoringStaticAnalysis(new RefactoringStaticAnalysis(List.of(new JavaScriptStaticAnalyzer())));
        String javascript = """
                schema_version: 1
                language: JAVASCRIPT
                base:
                  weights: {correctness: 70, performance: 0, complexity: 20, style: 10}
                  style_checks: [UNUSED_CODE]
                """;

        ValidationOutcome refactoring = validator.validate(codec.parse(javascript, RubricCodec.Format.YAML,
                new Issues()), true);
        ValidationOutcome algorithms = validator.validate(codec.parse(javascript, RubricCodec.Format.YAML,
                new Issues()), false);

        assertThat(refactoring.errors()).isEmpty();
        assertThat(refactoring.rubric().document().base().styleChecks()).containsExactly("UNUSED_CODE");
        assertThat(algorithms.errors()).extracting(FieldIssue::code)
                .contains(IssueCode.DIMENSION_NOT_APPLICABLE, IssueCode.STYLE_CHECK_NOT_APPLICABLE);
    }

    @Test
    void aJavaScriptRefactoringDocumentWithoutStyleChecksUsesTheRefactoringDefaults() {
        validator.setRefactoringStaticAnalysis(new RefactoringStaticAnalysis(List.of(new JavaScriptStaticAnalyzer())));
        String javascript = """
                schema_version: 1
                language: JAVASCRIPT
                base:
                  weights: {correctness: 70, performance: 0, complexity: 20, style: 10}
                """;

        ValidationOutcome outcome = validator.validate(codec.parse(javascript, RubricCodec.Format.YAML,
                new Issues()), true);

        assertThat(outcome.errors()).isEmpty();
        assertThat(outcome.rubric().document().base().styleChecks())
                .containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");
    }

    @Test
    void aBlockWithWeightButNoCriterionThatAppliesIsRejected() {
        String javascript = """
                schema_version: 1
                language: JAVASCRIPT
                base:
                  weights: {correctness: 70, performance: 0, complexity: 0, style: 0}
                criteria:
                  block_weight: 30
                  items:
                    - criterion_id: java_only
                """;

        ValidationOutcome outcome = validate(javascript, RubricCodec.Format.YAML);

        assertThat(outcome.errors()).extracting(FieldIssue::code).contains(IssueCode.NO_APPLICABLE_CRITERION);
    }

    @Test
    void criteriaWithoutBlockWeightAreWarnedAsInert() {
        String inert = JAVA_ONLY.replace("block_weight: 30", "block_weight: 0")
                .replace("correctness: 50", "correctness: 80");

        ValidationOutcome outcome = validate(inert, RubricCodec.Format.YAML);

        assertThat(outcome.valid()).isTrue();
        assertThat(outcome.warnings()).extracting(FieldIssue::code).contains(IssueCode.INERT_CRITERIA);
    }

    @Test
    void anUnservedLanguageIsRejectedWithTheAvailableOnes() {
        ValidationOutcome outcome = validate(JAVA_ONLY.replace("language: JAVA", "language: TYPESCRIPT"),
                RubricCodec.Format.YAML);

        FieldIssue issue = outcome.errors().get(0);
        assertThat(issue.code()).isEqualTo(IssueCode.LANGUAGE_UNSUPPORTED);
        assertThat(issue.params().get("available")).isEqualTo(List.of("JAVA", "JAVASCRIPT"));
    }

    @Test
    void unreadableOrHostileTextIsRejectedWithoutThrowing() {
        assertThat(validate("a: [", RubricCodec.Format.YAML).errors()).extracting(FieldIssue::code)
                .containsExactly(IssueCode.UNREADABLE);
        assertThat(validate("{\"a\": 1,", RubricCodec.Format.JSON).errors()).extracting(FieldIssue::code)
                .containsExactly(IssueCode.UNREADABLE);
        assertThat(validate("{\"a\": 1, \"a\": 2}", RubricCodec.Format.JSON).errors())
                .extracting(FieldIssue::code).containsExactly(IssueCode.UNREADABLE);
        assertThat(validate("a: &x [1]\nb: *x\n", RubricCodec.Format.YAML).errors())
                .extracting(FieldIssue::code).containsExactly(IssueCode.UNREADABLE);
        assertThat(validate("x".repeat(RubricCodec.MAX_CHARACTERS + 1), RubricCodec.Format.YAML).errors())
                .extracting(FieldIssue::code).containsExactly(IssueCode.UNREADABLE);
        assertThat(validate("!!java.lang.Runtime {}", RubricCodec.Format.YAML).errors()).isNotEmpty();
    }

    @Test
    void unknownTopLevelFieldsAreRejectedByTheClosedSchema() {
        ValidationOutcome outcome = validate(JAVA_ONLY + "extra: true\n", RubricCodec.Format.YAML);

        assertThat(outcome.errors()).extracting(FieldIssue::code).containsExactly(IssueCode.UNKNOWN_FIELD);
        assertThat(outcome.errors().get(0).path()).isEqualTo("extra");
    }

    @Test
    void theRubricWithoutCriteriaKeepsTheFourDimensionsAndNoBlock() {
        ValidationOutcome outcome = validate("""
                schema_version: 1
                language: JAVA
                base:
                  weights: {correctness: 80, performance: 0, complexity: 0, style: 20}
                """, RubricCodec.Format.YAML);

        assertThat(outcome.errors()).isEmpty();
        assertThat(outcome.rubric().document().criteria()).isNull();
        assertThat(outcome.rubric().effective().dimensions().get("custom_criteria")).isEqualByComparingTo("0.00");
        assertThat(outcome.rubric().effective().dimensions().get("correctness")).isEqualByComparingTo("80.00");
    }

    private ValidationOutcome validate(String text, RubricCodec.Format format) {
        Issues parseIssues = new Issues();
        Object tree = codec.parse(text, format, parseIssues);
        if (tree == null) {
            return new ValidationOutcome(null, parseIssues.errors(), parseIssues.warnings());
        }
        return validator.validate(tree);
    }

    private String toJson(Map<String, Object> tree) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(tree);
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private CriterionCheck fake(String id, Importance importance, ProgrammingLanguage language,
            Applicability applicability) {
        CriterionDescriptor skeleton = new CriterionDescriptor(id, id, "fake", Category.PROJECT, importance,
                List.of(), List.of());
        LanguageAdapter adapter = new LanguageAdapter() {
            @Override
            public ProgrammingLanguage language() {
                return language;
            }

            @Override
            public Applicability applicability() {
                return applicability;
            }

            @Override
            public String note() {
                return applicability == Applicability.PARTIAL ? "Cubre sólo una parte" : "";
            }

            @Override
            public CriterionOutcome run(CheckInput input) {
                return CriterionOutcome.notApplicable("fake");
            }
        };
        return new AdapterCheck(skeleton, List.of(adapter), Map.of());
    }

    @Test
    void nonFiniteYamlNumbersAreFieldErrorsAndNotExceptions() {
        for (String literal : List.of(".nan", ".inf", "-.inf")) {
            ValidationOutcome weight = validate(JAVA_ONLY.replace("correctness: 50", "correctness: " + literal),
                    RubricCodec.Format.YAML);
            ValidationOutcome exact = validate(JAVA_ONLY.replace("exact_weight: 20", "exact_weight: " + literal),
                    RubricCodec.Format.YAML);

            assertThat(weight.rubric()).isNull();
            assertThat(weight.errors()).isNotEmpty();
            assertThat(exact.rubric()).isNull();
            assertThat(exact.errors()).isNotEmpty();
        }
    }
}
