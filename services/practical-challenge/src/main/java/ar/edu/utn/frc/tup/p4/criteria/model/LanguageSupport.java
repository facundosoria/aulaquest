package ar.edu.utn.frc.tup.p4.criteria.model;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

/**
 * What a criterion can do for one language.
 *
 * @param language the language
 * @param applicability whether the criterion applies and how fully
 * @param reason readable explanation, in Spanish, of a partial or missing support; empty when fully applicable
 * @param sinceRevision the revision of the catalog that added this support, or null when it was always there
 * @param legacyReason why the criterion did not apply to the language before {@code sinceRevision}
 */
@SuppressWarnings("PMD.CommentSize")
public record LanguageSupport(ProgrammingLanguage language, Applicability applicability, String reason,
        Integer sinceRevision, String legacyReason) {

    /**
     * Support that was always there.
     * @param supported the language
     * @param coverage whether the criterion applies and how fully
     * @param note readable explanation of a partial or missing support
     */
    public LanguageSupport(ProgrammingLanguage supported, Applicability coverage, String note) {
        this(supported, coverage, note, null, null);
    }

    /**
     * The support as a rubric of an older revision sees it.
     * @param revision the revision of the rubric
     * @return this support, or a not-applicable one if it was added after the revision
     */
    public LanguageSupport at(int revision) {
        if (sinceRevision == null || revision >= sinceRevision) {
            return this;
        }
        return new LanguageSupport(language, Applicability.NOT_APPLICABLE, legacyReason);
    }
}
