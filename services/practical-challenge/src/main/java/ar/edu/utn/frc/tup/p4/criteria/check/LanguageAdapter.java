package ar.edu.utn.frc.tup.p4.criteria.check;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

/**
 * How one criterion is measured in one language. Adding a language to a criterion means adding
 * an adapter; neither the engine nor the rubric contract changes.
 */
@SuppressWarnings("PMD.CommentSize")
public interface LanguageAdapter {

    /**
     * The language this adapter measures.
     * @return the language
     */
    ProgrammingLanguage language();

    /**
     * How fully the adapter covers what the criterion means.
     * @return applicable, or partial when only a part is measured
     */
    Applicability applicability();

    /**
     * Readable note, in Spanish, of what the adapter leaves out; empty when it covers everything.
     * @return the note
     */
    String note();

    /**
     * Measures one solution.
     * @param input the files and the validated parameters
     * @return the outcome
     */
    CriterionOutcome run(CheckInput input);
}
