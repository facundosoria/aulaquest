package ar.edu.utn.frc.tup.p4.criteria.check.sql;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.LanguageSupport;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import lombok.extern.slf4j.Slf4j;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * A criterion that exists only for SQL queries. It applies to SQL and is left out (NOT_APPLICABLE) in the other
 * languages, so it does not change the catalog of any of them. It never throws: an unreadable answer or an
 * unexpected failure leaves the criterion pending, and the block policy decides what happens to the grade.
 */
@Slf4j
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public final class SqlCriterionCheck implements CriterionCheck {

    /** Why the criterion does not apply to a code language. */
    private static final String ONLY_SQL = "Es un criterio de consultas SQL: no existe para otros lenguajes";

    /** Reason of an unexpected failure. */
    private static final String FAILED = "La herramienta falló al evaluar este criterio";

    /** Descriptor with the support of every language. */
    private final CriterionDescriptor descriptor;

    /** The measurement over the read submission. */
    private final BiFunction<CheckInput, SqlProject, CriterionOutcome> measurement;

    /** Extra rules over the parameter values. */
    private final Function<Map<String, Object>, Map<String, String>> rules;

    /**
     * Creates the criterion.
     * @param skeleton the descriptor without the language support
     * @param logic the measurement over the read submission
     * @param paramRules explains what is wrong in the parameter values, by id
     */
    public SqlCriterionCheck(CriterionDescriptor skeleton, BiFunction<CheckInput, SqlProject, CriterionOutcome> logic,
            Function<Map<String, Object>, Map<String, String>> paramRules) {
        this.measurement = logic;
        this.rules = paramRules;
        List<LanguageSupport> support = Arrays.stream(ProgrammingLanguage.values())
                .map(language -> language == ProgrammingLanguage.SQL
                        ? new LanguageSupport(language, Applicability.APPLICABLE, "")
                        : new LanguageSupport(language, Applicability.NOT_APPLICABLE, ONLY_SQL)).toList();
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
        return rules.apply(params);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CriterionOutcome evaluate(CheckInput input) {
        if (input.language() != ProgrammingLanguage.SQL) {
            return CriterionOutcome.notApplicable(ONLY_SQL);
        }
        try {
            SqlProject project = SqlProject.of(input.files());
            if (project.isEmpty()) {
                return CriterionOutcome.notApplicable("No hay una respuesta SQL (archivo .sql) para analizar");
            }
            String unreadable = SqlCriteria.unreadableReason(project);
            if (unreadable != null) {
                return CriterionOutcome.pending(unreadable, SqlProject.TOOL, SqlProject.VERSION);
            }
            return measurement.apply(input, project);
        } catch (IllegalArgumentException limit) {
            return CriterionOutcome.pending(limit.getMessage(), SqlProject.TOOL, SqlProject.VERSION);
        } catch (RuntimeException failure) {
            log.warn("Criterion {} failed for SQL", descriptor.id(), failure);
            return CriterionOutcome.pending(FAILED, SqlProject.TOOL, SqlProject.VERSION);
        }
    }
}
