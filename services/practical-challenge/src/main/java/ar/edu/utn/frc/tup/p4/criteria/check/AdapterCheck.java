package ar.edu.utn.frc.tup.p4.criteria.check;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.LanguageSupport;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import lombok.extern.slf4j.Slf4j;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A criterion built from one adapter per language. A language with no adapter is not applicable:
 * the criterion is left out of its rubric instead of scoring zero. A failing adapter makes the
 * criterion pending instead of failing the evaluation.
 */
@Slf4j
@SuppressWarnings({"PMD.AvoidFieldNameMatchingMethodName", "PMD.CommentSize"})
public final class AdapterCheck implements CriterionCheck {

    /** Reason given to a language nobody wrote an adapter for. */
    private static final String NO_ADAPTER = "Todavía no hay un adaptador para este lenguaje";

    /** Reason of a failure inside an adapter. */
    private static final String ADAPTER_FAILED = "La herramienta falló al evaluar este criterio";

    /** Descriptor with the support of every language filled in. */
    private final CriterionDescriptor descriptor;

    /** Adapters by language. */
    private final Map<ProgrammingLanguage, LanguageAdapter> adapters;

    /** Extra rules about the values of the parameters. */
    private final Function<Map<String, Object>, Map<String, String>> paramRules;

    /**
     * Creates the criterion.
     * @param skeleton the descriptor without the support of the languages
     * @param languageAdapters the adapters, at most one per language
     * @param notApplicable languages where the criterion cannot exist, each with its reason
     */
    public AdapterCheck(CriterionDescriptor skeleton, List<LanguageAdapter> languageAdapters,
            Map<ProgrammingLanguage, String> notApplicable) {
        this(skeleton, languageAdapters, notApplicable, params -> Map.of());
    }

    /**
     * Creates the criterion with extra rules about its parameters.
     * @param skeleton the descriptor without the support of the languages
     * @param languageAdapters the adapters, at most one per language
     * @param notApplicable languages where the criterion cannot exist, each with its reason
     * @param rules explains what is wrong with the values of the parameters, by parameter id
     */
    public AdapterCheck(CriterionDescriptor skeleton, List<LanguageAdapter> languageAdapters,
            Map<ProgrammingLanguage, String> notApplicable,
            Function<Map<String, Object>, Map<String, String>> rules) {
        this(skeleton, languageAdapters, notApplicable, rules, Map.of());
    }

    /**
     * Creates the criterion with languages that gained support after the original catalog. A rubric saved before
     * that keeps seeing the criterion as not applicable to them, with the reason it had then.
     * @param skeleton the descriptor without the support of the languages
     * @param languageAdapters the adapters, at most one per language
     * @param notApplicable languages where the criterion cannot exist, each with its reason
     * @param rules explains what is wrong with the values of the parameters, by parameter id
     * @param addedLater languages that have an adapter now but did not in the original catalog, each with the
     *        reason it was not applicable then
     */
    public AdapterCheck(CriterionDescriptor skeleton, List<LanguageAdapter> languageAdapters,
            Map<ProgrammingLanguage, String> notApplicable,
            Function<Map<String, Object>, Map<String, String>> rules,
            Map<ProgrammingLanguage, String> addedLater) {
        this.paramRules = rules;
        this.adapters = languageAdapters.stream()
                .collect(Collectors.toUnmodifiableMap(LanguageAdapter::language, Function.identity()));
        List<LanguageSupport> support = Arrays.stream(ProgrammingLanguage.values()).filter(ProgrammingLanguage::isCodeLanguage)
                .map(language -> supportOf(language, notApplicable, addedLater)).toList();
        this.descriptor = new CriterionDescriptor(skeleton.id(), skeleton.name(), skeleton.description(),
                skeleton.category(), skeleton.defaultImportance(), skeleton.params(), support);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CriterionDescriptor descriptor() {
        return descriptor;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, String> paramProblems(Map<String, Object> params) {
        return paramRules.apply(params);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CriterionOutcome evaluate(CheckInput input) {
        LanguageAdapter adapter = adapters.get(input.language());
        if (adapter == null) {
            return CriterionOutcome.notApplicable(descriptor.supportFor(input.language()).reason());
        }
        try {
            return adapter.run(input);
        } catch (RuntimeException failure) {
            log.warn("Criterion {} failed for {}", descriptor.id(), input.language(), failure);
            return CriterionOutcome.pending(ADAPTER_FAILED, null, null);
        }
    }

    private LanguageSupport supportOf(ProgrammingLanguage language, Map<ProgrammingLanguage, String> notApplicable,
            Map<ProgrammingLanguage, String> addedLater) {
        LanguageAdapter adapter = adapters.get(language);
        if (adapter != null && addedLater.containsKey(language)) {
            return new LanguageSupport(language, adapter.applicability(), adapter.note(),
                    ApplicabilityRevision.CURRENT, addedLater.get(language));
        }
        if (adapter != null) {
            return new LanguageSupport(language, adapter.applicability(), adapter.note());
        }
        return new LanguageSupport(language, Applicability.NOT_APPLICABLE,
                notApplicable.getOrDefault(language, NO_ADAPTER));
    }
}
