package ar.edu.utn.frc.tup.p4.criteria.check;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.criteria.tool.Globs;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Checks that the delivered project has the files it must have and none of the files it must not.
 * It is language independent: the same adapter serves every language. Each required glob that some
 * file matches, and each forbidden glob that no file matches, counts as satisfied; the score is the
 * percentage of satisfied rules.
 */
@SuppressWarnings({"PMD.AvoidFieldNameMatchingMethodName", "PMD.CommentSize"})
public final class ProjectStructureAdapter implements LanguageAdapter {

    /** Rule id of a missing required file. */
    static final String RULE_REQUIRED = "required_file";

    /** Rule id of a forbidden file that is present. */
    static final String RULE_FORBIDDEN = "forbidden_file";

    /** Name of the tool in the evidence. */
    static final String TOOL = "project-structure";

    /** Version of the tool in the evidence. */
    static final String TOOL_VERSION = "1";

    /** Percentage base. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Language this instance serves. */
    private final ProgrammingLanguage language;

    /**
     * Creates the adapter for a language.
     * @param served the language
     */
    public ProjectStructureAdapter(ProgrammingLanguage served) {
        this.language = served;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProgrammingLanguage language() {
        return language;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Applicability applicability() {
        return Applicability.APPLICABLE;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String note() {
        return "";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CriterionOutcome run(CheckInput input) {
        List<String> required = input.list("required_files");
        List<String> forbidden = input.list("forbidden_files");
        int rules = required.size() + forbidden.size();
        if (rules == 0) {
            return CriterionOutcome.notApplicable("No hay archivos requeridos ni prohibidos configurados");
        }
        List<String> paths = input.files().stream().map(SourceFile::getPath).map(Globs::normalize).sorted().toList();
        List<Evidence> findings = new ArrayList<>();
        int satisfied = 0;
        for (String pattern : required) {
            if (paths.stream().anyMatch(path -> Globs.matches(pattern, path))) {
                satisfied++;
            } else {
                findings.add(new Evidence(null, null, RULE_REQUIRED,
                        "Falta un archivo que coincida con '" + pattern + "'"));
            }
        }
        for (String pattern : forbidden) {
            List<String> present = paths.stream().filter(path -> Globs.matches(pattern, path))
                    .sorted(Comparator.naturalOrder()).toList();
            if (present.isEmpty()) {
                satisfied++;
            }
            present.forEach(path -> findings.add(new Evidence(path, null, RULE_FORBIDDEN,
                    "El archivo no debería estar en el proyecto (patrón '" + pattern + "')")));
        }
        BigDecimal score = HUNDRED.multiply(BigDecimal.valueOf(satisfied))
                .divide(BigDecimal.valueOf(rules), 2, RoundingMode.HALF_UP);
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("files_seen", String.valueOf(paths.size()));
        measures.put("rules", String.valueOf(rules));
        measures.put("rules_satisfied", String.valueOf(satisfied));
        return CriterionOutcome.completed(score, Applicability.APPLICABLE, findings, interpretation(required,
                forbidden, paths.size()), measures, TOOL, TOOL_VERSION);
    }

    private List<String> interpretation(List<String> required, List<String> forbidden, int seen) {
        List<String> lines = new ArrayList<>();
        lines.add("Se revisaron " + seen + " archivos del proyecto entregado; sólo se ven los que llegan al motor, "
                + "dentro de la raíz del editor");
        lines.add("Archivos requeridos: " + (required.isEmpty() ? "ninguno" : String.join(", ", required)));
        lines.add("Archivos prohibidos: " + (forbidden.isEmpty() ? "ninguno" : String.join(", ", forbidden)));
        lines.add("Puntaje: porcentaje de reglas cumplidas");
        return lines;
    }
}
