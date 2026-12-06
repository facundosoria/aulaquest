package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.golden.CoverageFixtures;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El plan de corrección le dice al alumno qué encontró cada criterio y no sólo cuánto sacó. La nota y la frase de
 * puntaje no cambian: la evidencia se agrega al final y un criterio sin hallazgos queda como estaba.
 */
class GradingPlanEvidenceFeedbackTest {

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    private final GradingPlanDeterministicEvaluator evaluator =
            new GradingPlanDeterministicEvaluator(catalog, new StaticAnalyzerRegistry());

    @Test
    void aCriterionThatFoundSomethingReturnsItWithTheScore() {
        var outcome = evaluate("short_functions");

        assertThat(outcome).isInstanceOf(GradingPlanDeterministicEvaluator.Accepted.class);
        var accepted = (GradingPlanDeterministicEvaluator.Accepted) outcome;
        assertThat(accepted.score()).isEqualByComparingTo("50");
        assertThat(accepted.evidence()).contains("La función 'processAll' recibe 6 parámetros (máximo 4)")
                .contains("StudentService.java:10").endsWith(".");
    }

    @Test
    void theStudentReadsWhatWasFoundAfterTheSentenceOfTheScore() {
        var accepted = (GradingPlanDeterministicEvaluator.Accepted) evaluate("clear_naming");

        String text = GradingPlanPublicationService.deterministicFeedback(accepted.score(), accepted.evidence());

        assertThat(text).startsWith("El criterio se cumple parcialmente (61.54 de 100). Qué se encontró: ")
                .contains("El nombre 'a' es demasiado corto");
    }

    @Test
    void aCriterionWithNothingToReportKeepsTheSentenceItAlwaysHad() {
        assertThat(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("100"), null))
                .isEqualTo(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("100")))
                .isEqualTo("El criterio se cumple plenamente (100 de 100).");
        assertThat(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("40"), "  "))
                .isEqualTo("El criterio se cumple parcialmente (40 de 100).");
    }

    @Test
    void theOutcomeWithoutEvidenceEqualsTheOneOfBefore() {
        assertThat(new GradingPlanDeterministicEvaluator.Accepted(new BigDecimal("80"), " "))
                .isEqualTo(new GradingPlanDeterministicEvaluator.Accepted(new BigDecimal("80")));
        assertThat(new GradingPlanDeterministicEvaluator.Accepted(new BigDecimal("80"), "texto del alumno").toString())
                .isEqualTo("Accepted[score=80]");
    }

    @Test
    void onlyTheFirstFindingsAreNamedAndTheRestIsCounted() {
        List<Evidence> findings = new ArrayList<>();
        for (int index = 1; index <= 5; index++) {
            findings.add(new Evidence("src/A.java", index, "rule", "Hallazgo " + index));
        }

        String text = GradingPlanStudentEvidence.of(findings, 9);

        assertThat(text).isEqualTo("Hallazgo 1 (src/A.java:1); Hallazgo 2 (src/A.java:2); Hallazgo 3 (src/A.java:3);"
                + " y 6 hallazgo(s) más.");
        assertThat(GradingPlanStudentEvidence.of(List.of(), 0)).isNull();
        assertThat(GradingPlanStudentEvidence.of(List.of(new Evidence(null, null, "r", "Falta algo")), 1))
                .isEqualTo("Falta algo.");
    }

    @Test
    void theTextIsBoundedToWhatTheColumnKeeps() {
        List<Evidence> findings = List.of(new Evidence("a".repeat(600), 1, "r", "x".repeat(600)),
                new Evidence("b", 1, "r", "y"));

        assertThat(GradingPlanStudentEvidence.of(findings, 2)).hasSizeLessThanOrEqualTo(1000);
    }

    private GradingPlanDeterministicEvaluator.Outcome evaluate(String criterion) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : catalog.find(criterion).orElseThrow().descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        var item = new GradingPlanDocument.Item("item", GradingPlan.Source.DETERMINISTIC,
                GradingPlanDocument.ReferenceType.CATALOG_CRITERION, criterion, new BigDecimal("100"), 1, null,
                new GradingPlanDocument.Configuration(criterion, criterion, params));
        var document = new GradingPlanDocument(1, ProgrammingLanguage.JAVA, new BigDecimal("60"), List.of(item),
                List.of());
        return evaluator.evaluate(document, "item", CoverageFixtures.java(),
                RunnerResult.fromSandbox(null, List.of(), new BigDecimal("80")));
    }
}
