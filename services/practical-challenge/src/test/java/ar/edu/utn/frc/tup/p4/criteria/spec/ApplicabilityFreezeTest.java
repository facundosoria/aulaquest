package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.check.AdapterCheck;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.LanguageAdapter;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaEvaluator;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriterionResult;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.criteria.model.Category;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.services.CriteriaRubricSupport;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La aplicabilidad de un criterio por lenguaje crece con el catálogo, pero una rúbrica o un plan guardado tiene que
 * seguir puntuando con la que tenía al guardarse. Usa un criterio sintético al que se le «agrega» TypeScript, como
 * pasa con los criterios reales, y prueba que lo guardado no cambia de nota y que lo nuevo sí mide.
 */
class ApplicabilityFreezeTest {

    private static final String LEGACY_REASON = "TypeScript todavía no tiene lector";

    private static final List<SourceFile> FILES = List.of(SourceFile.builder().path("src/app.ts")
            .content("export const a = 1;").build());

    private final CriteriaCatalog catalog = new CriteriaCatalog(List.of(grownCriterion()));

    private final CriteriaEvaluator evaluator = new CriteriaEvaluator(catalog);

    @Test
    void aBlockStoredBeforeTheRevisionKeepsTheCriterionOutOfTheScore() {
        CriteriaReport report = evaluator.evaluate(FILES, ProgrammingLanguage.TYPESCRIPT, block(null));

        CriterionResult result = report.results().getFirst();
        assertThat(result.status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
        assertThat(result.reason()).isEqualTo(LEGACY_REASON);
        assertThat(result.weightInBlock()).isEqualByComparingTo("0");
        assertThat(result.score()).isNull();
    }

    @Test
    void aBlockStampedWithTheLegacyRevisionBehavesTheSame() {
        CriterionResult result = evaluator.evaluate(FILES, ProgrammingLanguage.TYPESCRIPT,
                block(ApplicabilityRevision.LEGACY)).results().getFirst();

        assertThat(result.status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
        assertThat(result.reason()).isEqualTo(LEGACY_REASON);
    }

    @Test
    void aBlockWrittenNowMeasuresTheNewLanguage() {
        CriterionResult result = evaluator.evaluate(FILES, ProgrammingLanguage.TYPESCRIPT,
                block(ApplicabilityRevision.CURRENT)).results().getFirst();

        assertThat(result.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(result.score()).isEqualByComparingTo("80");
        assertThat(result.weightInBlock()).isEqualByComparingTo("100");
    }

    @Test
    void theLanguagesThatAlwaysWorkedDoNotDependOnTheRevision() {
        for (Integer revision : new Integer[] {null, ApplicabilityRevision.LEGACY, ApplicabilityRevision.CURRENT}) {
            assertThat(evaluator.evaluate(FILES, ProgrammingLanguage.JAVA, block(revision)).results().getFirst()
                    .status()).isEqualTo(CriterionStatus.COMPLETED);
        }
    }

    @Test
    void theDescriptorAnswersByRevision() {
        CriterionDescriptor descriptor = grownCriterion().descriptor();

        assertThat(descriptor.supportFor(ProgrammingLanguage.TYPESCRIPT).applicability())
                .isEqualTo(Applicability.APPLICABLE);
        assertThat(descriptor.supportFor(ProgrammingLanguage.TYPESCRIPT, null).applicability())
                .isEqualTo(Applicability.NOT_APPLICABLE);
        assertThat(descriptor.supportFor(ProgrammingLanguage.TYPESCRIPT, 2).applicability())
                .isEqualTo(Applicability.APPLICABLE);
    }

    @Test
    void aStoredPlanKeepsTheItemUnavailableAndANewPlanMeasuresIt() {
        GradingPlanDeterministicEvaluator planEvaluator =
                new GradingPlanDeterministicEvaluator(catalog, new StaticAnalyzerRegistry());
        RunnerResult compiled = RunnerResult.fromSandbox(null, List.of(), new BigDecimal("80"));

        assertThat(planEvaluator.evaluate(plan(null), "grown", FILES, compiled))
                .isEqualTo(new GradingPlanDeterministicEvaluator.Unavailable(
                        GradingPlanDeterministicEvaluator.Reason.LANGUAGE_NOT_APPLICABLE));
        assertThat(planEvaluator.evaluate(plan(ApplicabilityRevision.CURRENT), "grown", FILES, compiled))
                .isEqualTo(new GradingPlanDeterministicEvaluator.Accepted(new BigDecimal("80")));
    }

    @Test
    void theRevisionIsReadAndWrittenBackAndAnInvalidOneIsRefused() {
        RubricCodec codec = new RubricCodec();
        Issues issues = new Issues();
        String json = "{\"block_weight\":50,\"pending_policy\":\"HOLD\",\"items\":[],\"applicability_revision\":2}";
        RubricDocument.Criteria read = new RubricReader().readCriteria(
                codec.parse(json, RubricCodec.Format.JSON, issues), issues);

        assertThat(issues.hasErrors()).isFalse();
        assertThat(read.applicabilityRevision()).isEqualTo(2);
        assertThat(codec.toJson(codec.criteriaTree(read))).isEqualTo(json);

        Issues invalid = new Issues();
        new RubricReader().readCriteria(codec.parse(json.replace("\"applicability_revision\":2",
                "\"applicability_revision\":3"), RubricCodec.Format.JSON, invalid), invalid);
        assertThat(invalid.hasErrors()).isTrue();
    }

    @Test
    void aBlockWithoutRevisionIsWrittenWithoutTheKeySoAStoredRubricRoundTripsExactly() {
        RubricCodec codec = new RubricCodec();

        assertThat(codec.criteriaTree(block(null))).doesNotContainKey("applicability_revision");
        assertThat(codec.criteriaTree(block(2))).containsEntry("applicability_revision", 2);
    }

    @Test
    void savingAnUnchangedLegacyBlockDoesNotCreateANewVersion() {
        CriteriaRubricSupport support = new CriteriaRubricSupport(null, new RubricCodec(), catalog);
        String stored = "{\"block_weight\":50,\"pending_policy\":\"HOLD\",\"items\":[]}";
        String candidate = "{\"block_weight\":50,\"pending_policy\":\"HOLD\",\"items\":[],\"applicability_revision\":2}";

        assertThat(support.sameCriteria(stored, candidate)).isTrue();
        assertThat(support.sameCriteria(candidate, stored)).isFalse();
        assertThat(support.sameCriteria(stored, stored.replace("50", "40"))).isFalse();
    }

    @Test
    void aBlockIsStampedWithTheCurrentRevisionWhenStoredAndKeepsTheOneItAlreadyHad() {
        CriteriaRubricSupport support = new CriteriaRubricSupport(null, new RubricCodec(), catalog);

        assertThat(support.criteriaJsonForStorage(block(null))).contains("\"applicability_revision\":2");
        assertThat(support.criteriaJsonForStorage(block(ApplicabilityRevision.LEGACY)))
                .contains("\"applicability_revision\":1");
    }

    private static RubricDocument.Criteria block(Integer revision) {
        return new RubricDocument.Criteria(50, PendingPolicy.HOLD,
                List.of(new RubricDocument.Item("grown", true, Importance.MEDIUM, null, Map.of())), revision);
    }

    private static GradingPlanDocument plan(Integer revision) {
        GradingPlanDocument.Item item = new GradingPlanDocument.Item("grown", GradingPlan.Source.DETERMINISTIC,
                GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "grown", new BigDecimal("100"), 1, null,
                new GradingPlanDocument.Configuration("Grown", "Grown", Map.of()));
        return new GradingPlanDocument(1, ProgrammingLanguage.TYPESCRIPT, new BigDecimal("60"), List.of(item),
                List.of(), null, revision);
    }

    private static AdapterCheck grownCriterion() {
        CriterionDescriptor skeleton = new CriterionDescriptor("grown", "Grown", "Criterio que ganó TypeScript",
                Category.PROJECT, Importance.MEDIUM, List.of(), List.of());
        return new AdapterCheck(skeleton, List.of(adapter(ProgrammingLanguage.JAVA),
                adapter(ProgrammingLanguage.TYPESCRIPT)), Map.of(), params -> Map.of(),
                Map.of(ProgrammingLanguage.TYPESCRIPT, LEGACY_REASON));
    }

    private static LanguageAdapter adapter(ProgrammingLanguage language) {
        return new LanguageAdapter() {
            @Override
            public ProgrammingLanguage language() {
                return language;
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
                return CriterionOutcome.completed(new BigDecimal("80"), Applicability.APPLICABLE, List.of(),
                        List.of(), Map.of(), "test", "1");
            }
        };
    }
}
