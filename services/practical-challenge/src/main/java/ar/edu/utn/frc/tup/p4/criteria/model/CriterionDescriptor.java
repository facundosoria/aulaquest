package ar.edu.utn.frc.tup.p4.criteria.model;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.Optional;

/**
 * Everything a client needs to show and configure a criterion: texts in Spanish with a stable
 * id, parameters with their limits, the default importance and the support of every language.
 *
 * @param id stable snake_case id
 * @param name short name, in Spanish
 * @param description what the criterion measures and how it scores, in Spanish
 * @param category group of the catalog
 * @param defaultImportance importance used when the rubric does not choose one
 * @param params the parameters, in display order
 * @param support one entry per language
 */
@SuppressWarnings("PMD.CommentSize")
public record CriterionDescriptor(String id, String name, String description, Category category,
        Importance defaultImportance, List<ParamSpec> params, List<LanguageSupport> support) {

    /**
     * Support of a language.
     * @param language the language
     * @return the support, or a not-applicable entry when the descriptor does not know the language
     */
    public LanguageSupport supportFor(ProgrammingLanguage language) {
        return support.stream().filter(entry -> entry.language() == language).findFirst()
                .orElse(new LanguageSupport(language, Applicability.NOT_APPLICABLE, "Lenguaje sin soporte"));
    }

    /**
     * Support of a language as a rubric or plan of a given revision sees it. A support added after that revision
     * is not applicable for it, so a stored document keeps scoring with what it had when it was saved.
     * @param language the language
     * @param revision the stored revision of the document, or null for a document older than the field
     * @return the support at that revision
     */
    public LanguageSupport supportFor(ProgrammingLanguage language, Integer revision) {
        return supportFor(language).at(ApplicabilityRevision.ofStored(revision));
    }

    /**
     * Parameter by id.
     * @param paramId the id of the parameter
     * @return the parameter, or empty if the criterion has none with that id
     */
    public Optional<ParamSpec> param(String paramId) {
        return params.stream().filter(spec -> spec.id().equals(paramId)).findFirst();
    }
}
