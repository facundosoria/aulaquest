package ar.edu.utn.frc.tup.p4.criteria.eval;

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
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/** Evaluation of a block with real and fake criteria in mixed states. */
class CriteriaEvaluatorTest {

    private static final List<SourceFile> FILES = List.of(
            SourceFile.builder().path("Main.java").content("class Main {}").build(),
            SourceFile.builder().path("README.md").content("# Hola").build());

    private CriteriaEvaluator evaluator;

    @BeforeEach
    void setUp() {
        List<CriterionCheck> checks = new ArrayList<>(List.of(new CriteriaConfiguration().projectStructureCriterion()));
        checks.add(fake("always_full", input -> done("100")));
        checks.add(fake("half", input -> done("50")));
        checks.add(fake("broken", input -> {
            throw new IllegalStateException("tool crashed with a secret path");
        }));
        checks.add(fake("pending", input -> CriterionOutcome.pending("No terminó", "fake", "1")));
        evaluator = new CriteriaEvaluator(new CriteriaCatalog(checks));
    }

    @Test
    void theProjectStructureOfARealSolutionIsScoredFromTheFiles() {
        CriteriaReport report = evaluator.evaluate(FILES, ProgrammingLanguage.JAVA, criteria(PendingPolicy.HOLD,
                item("project_structure", Map.of("required_files", List.of("README.md", "LICENSE"),
                        "forbidden_files", List.of("target/")))));

        CriterionResult result = report.results().get(0);
        assertThat(result.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(result.score()).isEqualByComparingTo("66.67");
        assertThat(result.evidence()).hasSize(1);
        assertThat(result.evidence().get(0).rule()).isEqualTo("required_file");
        assertThat(result.evidence().get(0).message()).contains("LICENSE");
        assertThat(result.tool()).isEqualTo("project-structure");
        assertThat(result.interpretation()).isNotEmpty();
    }

    @Test
    void aForbiddenFileShowsUpAsEvidenceWithItsPath() {
        List<SourceFile> files = new ArrayList<>(FILES);
        files.add(SourceFile.builder().path("target/classes/Main.class").content("x").build());

        CriteriaReport report = evaluator.evaluate(files, ProgrammingLanguage.JAVA, criteria(PendingPolicy.HOLD,
                item("project_structure", Map.of("forbidden_files", List.of("target/", "*.class")))));

        CriterionResult result = report.results().get(0);
        assertThat(result.score()).isEqualByComparingTo("0.00");
        assertThat(result.evidence()).extracting(evidence -> evidence.file())
                .containsOnly("target/classes/Main.class");
        assertThat(result.totalFindings()).isEqualTo(2);
    }

    @Test
    void aCriterionWithNothingConfiguredDoesNotApplyInsteadOfScoringZero() {
        CriteriaReport report = evaluator.evaluate(FILES, ProgrammingLanguage.JAVA,
                criteria(PendingPolicy.HOLD, item("project_structure", Map.of())));

        assertThat(report.results().get(0).status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
        assertThat(report.state()).isEqualTo(CriteriaReport.State.NOT_APPLICABLE);
    }

    @Test
    void aCrashingCriterionIsPendingAndHidesTheInternalMessage() {
        CriteriaReport report = evaluator.evaluate(FILES, ProgrammingLanguage.JAVA, criteria(PendingPolicy.HOLD,
                item("always_full", Map.of()), item("broken", Map.of())));

        CriterionResult broken = report.results().get(1);
        assertThat(broken.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(broken.reason()).doesNotContain("secret");
        assertThat(report.state()).isEqualTo(CriteriaReport.State.PENDING_REVIEW);
    }

    @Test
    void mixedStatesFollowThePolicyOfTheRubric() {
        RubricDocument.Criteria hold = criteria(PendingPolicy.HOLD, item("always_full", Map.of()),
                item("half", Map.of()), item("pending", Map.of()));
        RubricDocument.Criteria exclude = criteria(PendingPolicy.EXCLUDE, item("always_full", Map.of()),
                item("half", Map.of()), item("pending", Map.of()));

        CriteriaReport held = evaluator.evaluate(FILES, ProgrammingLanguage.JAVA, hold);
        CriteriaReport excluded = evaluator.evaluate(FILES, ProgrammingLanguage.JAVA, exclude);

        assertThat(held.state()).isEqualTo(CriteriaReport.State.PENDING_REVIEW);
        assertThat(held.score()).isNull();
        assertThat(excluded.state()).isEqualTo(CriteriaReport.State.COMPLETED);
        assertThat(excluded.score()).isEqualByComparingTo("75.00");
        assertThat(excluded.countedWeight()).isEqualByComparingTo("66.67");
    }

    @Test
    void aDisabledCriterionIsNotEvaluatedNorListed() {
        RubricDocument.Criteria criteria = new RubricDocument.Criteria(30, PendingPolicy.HOLD, List.of(
                new RubricDocument.Item("always_full", true, Importance.MEDIUM, null, Map.of()),
                new RubricDocument.Item("broken", false, Importance.MEDIUM, null, Map.of())));

        CriteriaReport report = evaluator.evaluate(FILES, ProgrammingLanguage.JAVA, criteria);

        assertThat(report.results()).extracting(CriterionResult::criterionId).containsExactly("always_full");
        assertThat(report.results().get(0).weightInBlock()).isEqualByComparingTo("100.00");
    }

    @Test
    void aCriterionThatDoesNotApplyToTheLanguageIsReportedAndLeftOut() {
        CriteriaReport report = evaluator.evaluate(FILES, ProgrammingLanguage.TYPESCRIPT, criteria(
                PendingPolicy.HOLD, item("always_full", Map.of()), item("half", Map.of())));

        assertThat(report.results()).extracting(CriterionResult::status)
                .containsExactly(CriterionStatus.NOT_APPLICABLE, CriterionStatus.NOT_APPLICABLE);
        assertThat(report.results().get(0).reason()).isNotBlank();
        assertThat(report.state()).isEqualTo(CriteriaReport.State.NOT_APPLICABLE);
    }

    @Test
    void theSameInputAlwaysGivesTheSameReport() {
        RubricDocument.Criteria criteria = criteria(PendingPolicy.EXCLUDE, item("always_full", Map.of()),
                item("half", Map.of()), item("project_structure", Map.of("required_files", List.of("README.md"),
                        "forbidden_files", List.of("target/"))));

        assertThat(evaluator.evaluate(FILES, ProgrammingLanguage.JAVA, criteria))
                .isEqualTo(evaluator.evaluate(FILES, ProgrammingLanguage.JAVA, criteria));
    }

    private RubricDocument.Criteria criteria(PendingPolicy policy, RubricDocument.Item... items) {
        return new RubricDocument.Criteria(30, policy, List.of(items));
    }

    private RubricDocument.Item item(String id, Map<String, Object> params) {
        Map<String, Object> full = new java.util.LinkedHashMap<>();
        full.put("required_files", List.of());
        full.put("forbidden_files", List.of());
        boolean structure = "project_structure".equals(id);
        return new RubricDocument.Item(id, true, Importance.MEDIUM, null, structure ? merge(full, params) : params);
    }

    private Map<String, Object> merge(Map<String, Object> defaults, Map<String, Object> given) {
        Map<String, Object> merged = new java.util.LinkedHashMap<>(defaults);
        merged.putAll(given);
        return merged;
    }

    private CriterionOutcome done(String score) {
        return CriterionOutcome.completed(new BigDecimal(score), Applicability.APPLICABLE, List.of(), List.of("fake"),
                Map.of(), "fake", "1");
    }

    private CriterionCheck fake(String id, Function<CheckInput, CriterionOutcome> behavior) {
        CriterionDescriptor skeleton = new CriterionDescriptor(id, id, "fake", Category.PROJECT, Importance.MEDIUM,
                List.of(), List.of());
        LanguageAdapter adapter = new LanguageAdapter() {
            @Override
            public ProgrammingLanguage language() {
                return ProgrammingLanguage.JAVA;
            }

            @Override
            public Applicability applicability() {
                return Applicability.APPLICABLE;
            }

            @Override
            public String note() {
                return "";
            }

            @Override
            public CriterionOutcome run(CheckInput input) {
                return behavior.apply(input);
            }
        };
        return new AdapterCheck(skeleton, List.of(adapter), Map.of(ProgrammingLanguage.TYPESCRIPT,
                "No existe en TypeScript"));
    }
}
