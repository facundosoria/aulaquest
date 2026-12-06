package ar.edu.utn.frc.tup.p4.criteria.check;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.criteria.tool.Globs;
import ar.edu.utn.frc.tup.p4.criteria.tool.SafeRegex;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Counts how many times a text or a regular expression appears in the files of the project, and compares
 * the count with a minimum and a maximum. The interpretation (which files, whether comments and case count)
 * goes explicit into the evidence, because «more than 40 letters e» means different things depending on it.
 *
 * <p>The count is within the range: 100. Below the minimum the score is the share of the minimum reached;
 * above the maximum it is the maximum over the count. The regular expression is protected against ReDoS: a
 * limit on the pattern and on the text, and a time limit per file; if it is hit, the criterion is pending.
 */
@SuppressWarnings({"PMD.AvoidFieldNameMatchingMethodName", "PMD.CommentSize"})
public final class TextCountAdapter implements LanguageAdapter {

    /** Rule id of the count. */
    private static final String RULE = "text_count";

    /** Percentage base. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimal places of a score. */
    private static final int SCALE = 2;

    /** Language this instance serves. */
    private final ProgrammingLanguage language;

    /** Guard of the regular expression. */
    private final SafeRegex regex;

    /**
     * Creates the adapter for a language.
     * @param served the language
     * @param guard the guard that bounds the regular expression
     */
    public TextCountAdapter(ProgrammingLanguage served, SafeRegex guard) {
        this.language = served;
        this.regex = guard;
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
        String text = input.text("pattern");
        boolean useRegex = input.bool("use_regex");
        if (SafeRegex.problem(text, useRegex) != null) {
            return CriterionOutcome.notApplicable("No hay un patrón válido para contar");
        }
        int min = input.integer("min_count");
        int max = input.integer("max_count");
        boolean comments = input.bool("include_comments");
        boolean sensitive = input.bool("case_sensitive");
        List<String> globs = input.list("file_globs");
        Pattern pattern = SafeRegex.compile(text, useRegex, sensitive);
        List<SourceFile> files = input.files().stream().filter(file -> file.getContent() != null
                && (globs.isEmpty() || globs.stream().anyMatch(glob -> Globs.matches(glob, file.getPath()))))
                .sorted(Comparator.comparing(SourceFile::getPath)).toList();
        List<Evidence> findings = new ArrayList<>();
        int total = 0;
        try {
            for (SourceFile file : files) {
                String content = comments ? file.getContent() : withoutComments(file.getContent());
                int count = regex.count(pattern, content);
                total += count;
                if (count > 0) {
                    findings.add(new Evidence(file.getPath(), null, RULE, count + " coincidencias"));
                }
            }
        } catch (SafeRegex.RegexTimeoutException late) {
            return CriterionOutcome.pending(late.getMessage(), "regex", "java");
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("count", String.valueOf(total));
        measures.put("files_counted", String.valueOf(files.size()));
        List<String> interpretation = List.of(
                "Se cuenta " + (useRegex ? "la expresión regular " : "el texto ") + "'" + text + "' en "
                        + files.size() + " archivos" + (globs.isEmpty() ? "" : " que coinciden con "
                        + String.join(", ", globs)),
                "Comentarios: " + (comments ? "se cuentan" : "no se cuentan (se quitan // y /* */, de forma "
                        + "aproximada)") + ". Mayúsculas y minúsculas: " + (sensitive ? "se distinguen"
                        : "no se distinguen"),
                "Rango aceptado: de " + min + " a " + max + ". Puntaje: 100 dentro del rango; debajo del mínimo, "
                        + "la parte del mínimo alcanzada; arriba del máximo, máximo sobre cantidad");
        return CriterionOutcome.completed(score(total, min, max), Applicability.APPLICABLE, findings, interpretation,
                measures, "text-count", "1");
    }

    private BigDecimal score(int count, int min, int max) {
        if (count < min) {
            return HUNDRED.multiply(BigDecimal.valueOf(count)).divide(BigDecimal.valueOf(min), SCALE,
                    RoundingMode.HALF_UP);
        }
        if (count > max) {
            return max == 0 ? BigDecimal.ZERO.setScale(SCALE) : HUNDRED.multiply(BigDecimal.valueOf(max))
                    .divide(BigDecimal.valueOf(count), SCALE, RoundingMode.HALF_UP);
        }
        return HUNDRED.setScale(SCALE, RoundingMode.HALF_UP);
    }

    private String withoutComments(String content) {
        return content.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//.*$", "");
    }
}
