package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.math.BigDecimal;
import java.util.List;

/**
 * Share of every criterion inside the criteria block, for a language. It is the same computation
 * the validator shows as the effective weights, so what is evaluated is what the author saw.
 */
@SuppressWarnings("PMD.CommentSize")
public final class BlockWeights {

    /** Calculator of the shares. */
    private static final WeightCalculator CALCULATOR = new WeightCalculator();

    private BlockWeights() {
    }

    /**
     * Percentage of the block each criterion takes.
     * @param items the criteria of the block, in rubric order
     * @param language the language of the solution
     * @param catalog the closed catalog, to know what applies to the language
     * @return the percentage of each criterion, in the same order; zero for the ones that do not count
     */
    public static List<BigDecimal> of(List<RubricDocument.Item> items, ProgrammingLanguage language,
            CriteriaCatalog catalog) {
        return of(items, language, catalog, ApplicabilityRevision.CURRENT);
    }

    /**
     * Percentage of the block each criterion takes, with the applicability a stored rubric was saved with.
     * @param items the criteria of the block, in rubric order
     * @param language the language of the solution
     * @param catalog the closed catalog, to know what applies to the language
     * @param revision the revision of the applicability of the block; null for a block older than the field
     * @return the percentage of each criterion, in the same order; zero for the ones that do not count
     */
    public static List<BigDecimal> of(List<RubricDocument.Item> items, ProgrammingLanguage language,
            CriteriaCatalog catalog, Integer revision) {
        List<WeightCalculator.Entry> entries = items.stream().map(item -> new WeightCalculator.Entry(
                item.criterionId(), item.enabled(), applicability(item, language, catalog, revision),
                item.importance() == null ? 0 : item.importance().level(), item.exactWeight())).toList();
        return CALCULATOR.inBlock(entries);
    }

    private static Applicability applicability(RubricDocument.Item item, ProgrammingLanguage language,
            CriteriaCatalog catalog, Integer revision) {
        return catalog.find(item.criterionId())
                .map(check -> check.descriptor().supportFor(item.languageIn(language), revision).applicability())
                .orElse(Applicability.NOT_APPLICABLE);
    }
}
