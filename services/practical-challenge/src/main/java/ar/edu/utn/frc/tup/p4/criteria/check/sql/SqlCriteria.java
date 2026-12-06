package ar.edu.utn.frc.tup.p4.criteria.check.sql;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;

import net.sf.jsqlparser.statement.select.AllColumns;
import net.sf.jsqlparser.statement.select.AllTableColumns;
import net.sf.jsqlparser.statement.select.Join;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.SelectItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The measurement of each SQL quality criterion, read from the tree built by JSqlParser. The units and scoring
 * functions are those of the other languages: the percentage of units that comply, or 100 minus a discount per
 * problem. An answer that cannot be read leaves the criterion pending, never failing it.
 */
@SuppressWarnings({
    "PMD.CommentSize",
    "PMD.TooManyMethods",
    "PMD.GodClass",
    "PMD.AvoidDuplicateLiterals",
    "PMD.CognitiveComplexity",
    "PMD.LiteralsFirstInComparisons"})
public final class SqlCriteria {

    /** Maximum score. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Score decimals. */
    private static final int SCALE = 2;

    /** Points discounted by each forbidden construct. */
    private static final int FORBIDDEN_POINTS = 25;

    /** Clauses the rubric may require. */
    public static final List<String> CLAUSES = List.of("WHERE", "GROUP BY", "HAVING", "ORDER BY", "JOIN", "DISTINCT",
            "SUBQUERY");

    /** Constructs the rubric may forbid. */
    public static final List<String> CONSTRUCTS = List.of("DISTINCT", "SUBQUERY", "CORRELATED_SUBQUERY", "UNION");

    private SqlCriteria() {
    }

    /**
     * No SELECT *.
     * @param input the validated parameters
     * @param project the submission
     * @return the outcome
     */
    public static CriterionOutcome noSelectStar(CheckInput input, SqlProject project) {
        boolean allowInExists = input.bool("allow_in_exists");
        List<SqlProject.Query> queries = project.queries();
        if (queries.isEmpty()) {
            return CriterionOutcome.notApplicable("La respuesta no contiene ninguna consulta SELECT");
        }
        List<Evidence> findings = new ArrayList<>();
        for (SqlProject.Query query : queries) {
            if (usesStar(query.select()) && !(allowInExists && query.insideExists())) {
                findings.add(new Evidence(query.file(), query.line(), "select_star",
                        "La consulta usa SELECT *: nombrá las columnas que necesitás"));
            }
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("queries", String.valueOf(queries.size()));
        measures.put("with_select_star", String.valueOf(findings.size()));
        List<String> interpretation = header(project);
        interpretation.add(allowInExists
                ? "Un SELECT * dentro de una subconsulta EXISTS está permitido, porque ahí sólo importa que haya filas"
                : "Se revisan todas las consultas, también las que están dentro de un EXISTS");
        interpretation.add("Puntaje: porcentaje de consultas sin SELECT *");
        return done(proportion(queries.size(), findings.size()), findings, interpretation, measures);
    }

    private static boolean usesStar(PlainSelect select) {
        for (SelectItem<?> item : select.getSelectItems()) {
            if (item.getExpression() instanceof AllColumns || item.getExpression() instanceof AllTableColumns) {
                return true;
            }
        }
        return false;
    }

    /**
     * JOIN ... ON instead of FROM a, b WHERE.
     * @param input the validated parameters
     * @param project the submission
     * @return the outcome
     */
    public static CriterionOutcome explicitJoins(CheckInput input, SqlProject project) {
        List<SqlProject.Query> joined = project.queries().stream().filter(query -> joinCount(query.select()) > 0)
                .toList();
        if (joined.isEmpty()) {
            return CriterionOutcome.notApplicable("Ninguna consulta combina más de una tabla");
        }
        List<Evidence> findings = new ArrayList<>();
        for (SqlProject.Query query : joined) {
            if (query.select().getJoins().stream().anyMatch(Join::isSimple)) {
                findings.add(new Evidence(query.file(), query.line(), "implicit_join",
                        "Las tablas se combinan con una coma en el FROM; usá JOIN ... ON"));
            }
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("queries_with_several_tables", String.valueOf(joined.size()));
        measures.put("with_implicit_join", String.valueOf(findings.size()));
        List<String> interpretation = header(project);
        interpretation.add("Se miran las consultas con más de una tabla; la coma en el FROM cuenta como unión implícita");
        interpretation.add("Puntaje: porcentaje de esas consultas que usan JOIN ... ON");
        return done(proportion(joined.size(), findings.size()), findings, interpretation, measures);
    }

    private static int joinCount(PlainSelect select) {
        return select.getJoins() == null ? 0 : select.getJoins().size();
    }

    /**
     * Meaningful aliases.
     * @param input the validated parameters
     * @param project the submission
     * @return the outcome
     */
    public static CriterionOutcome clearAliases(CheckInput input, SqlProject project) {
        int minimum = input.integer("min_length");
        Set<String> allowed = new HashSet<>();
        input.list("allowed_short_aliases").forEach(name -> allowed.add(name.strip().toLowerCase(Locale.ROOT)));
        List<Evidence> findings = new ArrayList<>();
        int declared = 0;
        for (SqlProject.Query query : project.queries()) {
            for (SqlProject.AliasUse alias : SqlProject.aliasesOf(query.select())) {
                declared++;
                String name = alias.name().replaceAll("^[\"`\\[]|[\"`\\]]$", "");
                if (name.length() < minimum && !allowed.contains(name.toLowerCase(Locale.ROOT))) {
                    findings.add(new Evidence(query.file(), alias.line(), "short_alias", "El alias '" + name
                            + "' de " + (alias.kind().equals("table") ? "la tabla" : "la columna")
                            + " es demasiado corto (mínimo " + minimum + " caracteres)"));
                }
            }
        }
        if (declared == 0) {
            return CriterionOutcome.notApplicable("La respuesta no declara ningún alias");
        }
        findings.sort(Comparator.comparing(Evidence::file).thenComparing(Evidence::line));
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("aliases", String.valueOf(declared));
        measures.put("short_aliases", String.valueOf(findings.size()));
        List<String> interpretation = header(project);
        interpretation.add("Alias de tablas y de columnas de al menos " + minimum + " caracteres; se permiten: "
                + (allowed.isEmpty() ? "ninguno" : String.join(", ", allowed.stream().sorted().toList())));
        interpretation.add("Puntaje: porcentaje de alias que cumplen");
        return done(proportion(declared, findings.size()), findings, interpretation, measures);
    }

    /**
     * Clauses the statement requires.
     * @param input the validated parameters
     * @param project the submission
     * @return the outcome
     */
    public static CriterionOutcome requiredClauses(CheckInput input, SqlProject project) {
        List<String> required = normalized(input.list("required_clauses"));
        if (required.isEmpty()) {
            return CriterionOutcome.notApplicable("La rúbrica no exige ninguna cláusula");
        }
        List<SqlProject.Query> queries = project.queries();
        List<Evidence> findings = new ArrayList<>();
        int met = 0;
        Map<String, String> measures = new LinkedHashMap<>();
        for (String clause : required) {
            boolean present = queries.stream().anyMatch(query -> has(query, clause));
            measures.put(clause.toLowerCase(Locale.ROOT).replace(' ', '_'), String.valueOf(present));
            if (present) {
                met++;
            } else {
                findings.add(new Evidence(null, null, "missing_clause", "La consigna pide usar " + clause
                        + " y no aparece en la respuesta"));
            }
        }
        List<String> interpretation = header(project);
        interpretation.add("Cláusulas exigidas: " + String.join(", ", required));
        interpretation.add("Puntaje: porcentaje de cláusulas exigidas que aparecen");
        return done(proportion(required.size(), required.size() - met), findings, interpretation, measures);
    }

    private static boolean has(SqlProject.Query query, String clause) {
        PlainSelect select = query.select();
        return switch (clause) {
            case "WHERE" -> select.getWhere() != null;
            case "GROUP BY" -> select.getGroupBy() != null;
            case "HAVING" -> select.getHaving() != null;
            case "ORDER BY" -> select.getOrderByElements() != null && !select.getOrderByElements().isEmpty();
            case "JOIN" -> select.getJoins() != null && select.getJoins().stream().anyMatch(join -> !join.isSimple());
            case "DISTINCT" -> select.getDistinct() != null;
            case "SUBQUERY" -> query.nested();
            default -> false;
        };
    }

    /**
     * Forbidden constructs.
     * @param input the validated parameters
     * @param project the submission
     * @return the outcome
     */
    public static CriterionOutcome forbiddenConstructs(CheckInput input, SqlProject project) {
        List<String> forbidden = normalized(input.list("forbidden_constructs"));
        if (forbidden.isEmpty()) {
            return CriterionOutcome.notApplicable("La rúbrica no prohíbe ninguna construcción");
        }
        List<Evidence> findings = new ArrayList<>();
        for (SqlProject.Query query : project.queries()) {
            if (forbidden.contains("DISTINCT") && query.select().getDistinct() != null) {
                findings.add(new Evidence(query.file(), query.line(), "distinct",
                        "Se usa DISTINCT: revisá si no está tapando filas repetidas que vienen de un JOIN mal armado"));
            }
            if (forbidden.contains("SUBQUERY") && query.nested()) {
                findings.add(new Evidence(query.file(), query.line(), "subquery", "Se usa una subconsulta"));
            }
            if (forbidden.contains("CORRELATED_SUBQUERY") && correlated(query)) {
                findings.add(new Evidence(query.file(), query.line(), "correlated_subquery",
                        "La subconsulta usa columnas de la consulta que la contiene (subconsulta correlacionada)"));
            }
        }
        if (forbidden.contains("UNION")) {
            project.setOperations().forEach(use -> findings.add(new Evidence(use.file(), use.line(), "union",
                    "Se combinan resultados con UNION, INTERSECT o EXCEPT")));
        }
        findings.sort(Comparator.comparing((Evidence item) -> item.file() == null ? "" : item.file())
                .thenComparing(item -> item.line() == null ? 0 : item.line()));
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("violations", String.valueOf(findings.size()));
        List<String> interpretation = header(project);
        interpretation.add("Construcciones prohibidas: " + String.join(", ", forbidden));
        interpretation.add("Puntaje: 100 menos " + FORBIDDEN_POINTS + " puntos por cada uso, hasta 0");
        return done(discount(findings.size()), findings, interpretation, measures);
    }

    private static boolean correlated(SqlProject.Query query) {
        if (!query.nested()) {
            return false;
        }
        Set<String> outer = new HashSet<>();
        query.ancestors().forEach(ancestor -> outer.addAll(SqlProject.declaredNames(ancestor)));
        Set<String> own = SqlProject.declaredNames(query.select());
        outer.removeAll(own);
        return SqlProject.qualifiersUsed(query.select()).stream().anyMatch(outer::contains);
    }

    private static List<String> normalized(List<String> values) {
        return values.stream().map(value -> value.strip().toUpperCase(Locale.ROOT).replaceAll("\\s+", " "))
                .filter(value -> !value.isEmpty()).distinct().toList();
    }

    /**
     * Reason some answer could not be read, or null when all of them were read.
     * @param project the submission
     * @return the reason in Spanish, or null
     */
    public static String unreadableReason(SqlProject project) {
        List<SqlProject.SqlFile> broken = project.unreadable();
        if (broken.isEmpty()) {
            return null;
        }
        return "No se pudo leer " + broken.getFirst().path() + " como SQL: " + broken.getFirst().error();
    }

    private static List<String> header(SqlProject project) {
        List<String> lines = new ArrayList<>();
        lines.add("Se leyó la estructura de " + project.files().size() + " archivos SQL con " + SqlProject.TOOL + " "
                + SqlProject.VERSION + "; la consulta no se ejecuta");
        return lines;
    }

    private static CriterionOutcome done(BigDecimal score, List<Evidence> findings, List<String> interpretation,
            Map<String, String> measures) {
        return CriterionOutcome.completed(score, Applicability.APPLICABLE, findings, interpretation, measures,
                SqlProject.TOOL, SqlProject.VERSION);
    }

    private static BigDecimal proportion(int units, int bad) {
        int good = Math.max(0, units - Math.min(units, bad));
        return HUNDRED.multiply(BigDecimal.valueOf(good)).divide(BigDecimal.valueOf(units), SCALE,
                RoundingMode.HALF_UP);
    }

    private static BigDecimal discount(int violations) {
        return BigDecimal.valueOf(Math.max(0L, HUNDRED.longValue() - (long) violations * FORBIDDEN_POINTS))
                .setScale(SCALE, RoundingMode.HALF_UP);
    }
}
