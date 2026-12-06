package ar.edu.utn.frc.tup.p4.criteria.check.js;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaEvaluator;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaGoldenFixture;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the Phase 0 baseline of the JavaScript criteria: the report of the whole catalog on the
 * fixtures of {@link JsCriteriaTest}, with exact scores, weights and evidence. Phase A and B of
 * the deterministic C# rubric plan must leave both reports line-for-line identical.
 */
class JsCriteriaGoldenTest {

    private final CriteriaCatalog catalog = new CriteriaCatalog(new CriteriaConfiguration().allChecks());

    private final CriteriaEvaluator evaluator = new CriteriaEvaluator(catalog);

    @Test
    void theCleanSampleKeepsTheSameReport() {
        assertThat(render(JsCriteriaTest.clean())).isEqualTo(CriteriaGoldenFixture.read("js-clean.txt"));
    }

    @Test
    void theViolationsSampleKeepsTheSameReport() {
        assertThat(render(JsCriteriaTest.violations())).isEqualTo(CriteriaGoldenFixture.read("js-violations.txt"));
    }

    @Test
    void theReportIsDeterministic() {
        assertThat(render(JsCriteriaTest.violations())).isEqualTo(render(JsCriteriaTest.violations()));
    }

    private String render(List<SourceFile> files) {
        CriteriaReport report = evaluator.evaluate(files, ProgrammingLanguage.JAVASCRIPT,
                CriteriaGoldenFixture.fullCatalogRubric(catalog));
        return CriteriaGoldenFixture.render(report);
    }
}
