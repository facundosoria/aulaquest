package ar.edu.utn.frc.tup.p4.criteria.eval;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.ComponentScope;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.LanguageSupport;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.spec.BlockWeights;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Runs the enabled criteria of a rubric on a solution and scores the block. It never executes the
 * code of the student: every criterion only reads files. It is deterministic, and a criterion that
 * fails becomes PENDING instead of failing the evaluation.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public final class CriteriaEvaluator {

    /** Reason of a criterion the catalog no longer has. */
    private static final String UNKNOWN_CRITERION = "El criterio ya no existe en el catálogo";

    /** Reason of an unexpected failure. */
    private static final String FAILED = "El criterio no pudo evaluarse";

    /** The closed catalog. */
    private final CriteriaCatalog catalog;

    /** Combines the results into the score of the block. */
    private final CriteriaScorer scorer = new CriteriaScorer();

    /**
     * Creates the evaluator.
     * @param criteriaCatalog the closed catalog
     */
    public CriteriaEvaluator(CriteriaCatalog criteriaCatalog) {
        this.catalog = criteriaCatalog;
    }

    /**
     * Evaluates the block on a solution.
     * @param files every file of the solution
     * @param language the language of the solution
     * @param criteria the criteria block of the rubric
     * @return the report, with one result per enabled criterion
     */
    public CriteriaReport evaluate(List<SourceFile> files, ProgrammingLanguage language,
            RubricDocument.Criteria criteria) {
        List<RubricDocument.Item> items = criteria.items();
        Integer revision = criteria.applicabilityRevision();
        List<BigDecimal> weights = BlockWeights.of(items, language, catalog, revision);
        List<CriterionResult> results = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            RubricDocument.Item item = items.get(index);
            if (Boolean.TRUE.equals(item.enabled())) {
                results.add(resultOf(item, weights.get(index), files, language, revision));
            }
        }
        return scorer.score(criteria.pendingPolicy(), results);
    }

    private CriterionResult resultOf(RubricDocument.Item item, BigDecimal weight, List<SourceFile> files,
            ProgrammingLanguage language, Integer revision) {
        Optional<CriterionCheck> check = catalog.find(item.criterionId());
        if (check.isEmpty()) {
            return from(item.criterionId(), item.criterionId(), weight,
                    CriterionOutcome.pending(UNKNOWN_CRITERION, null, null));
        }
        String name = check.get().descriptor().name();
        String resultId = item.key();
        if (item.component() != null) {
            name = name + " (" + item.component() + ")";
            if (item.componentLanguage() == null) {
                return from(resultId, name, weight, CriterionOutcome.pending(
                        "El componente '" + item.component() + "' no tiene su ubicación resuelta", null, null));
            }
        }
        ProgrammingLanguage itemLanguage = item.languageIn(language);
        List<SourceFile> itemFiles = item.component() == null ? files
                : files.stream().filter(file -> ComponentScope.contains(item.componentRoot(), file.getPath())).toList();
        LanguageSupport support = check.get().descriptor().supportFor(itemLanguage, revision);
        if (support.applicability() == Applicability.NOT_APPLICABLE) {
            return from(resultId, name, BigDecimal.ZERO.setScale(2),
                    CriterionOutcome.notApplicable(support.reason()));
        }
        CriterionOutcome outcome;
        try {
            outcome = check.get().evaluate(new CheckInput(itemLanguage, itemFiles, item.params()));
        } catch (RuntimeException | StackOverflowError failure) {
            log.warn("Criterion {} failed", item.criterionId(), failure);
            outcome = CriterionOutcome.pending(FAILED, null, null);
        }
        BigDecimal effective = outcome.status() == CriterionStatus.NOT_APPLICABLE ? BigDecimal.ZERO.setScale(2) : weight;
        return from(resultId, name, effective, outcome);
    }

    private CriterionResult from(String id, String name, BigDecimal weight, CriterionOutcome outcome) {
        return new CriterionResult(id, name, outcome.status(), outcome.score(), weight, outcome.coverage(),
                outcome.evidence(), outcome.totalFindings(), outcome.interpretation(), outcome.measures(),
                outcome.tool(), outcome.toolVersion(), outcome.reason());
    }
}
