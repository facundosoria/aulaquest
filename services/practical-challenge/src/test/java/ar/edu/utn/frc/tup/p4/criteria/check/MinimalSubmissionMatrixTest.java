package ar.edu.utn.frc.tup.p4.criteria.check;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Audit of every catalog check on the smallest submissions a student can deliver. The matrix answers
 * which criteria answer "nothing to measure" (they leave the calculation), which stay unresolved
 * (they hold a run in review) and which score normally. It is part of the contract of the hybrid
 * grading plan: a new check or a change in an adapter has to update it consciously.
 *
 * <p>Cells: C = completed, NA = not applicable for this content, AP = advisory pending,
 * PE = pending (tool unavailable), EX = exception escaping the check.
 */
class MinimalSubmissionMatrixTest {

    private static final String HEADER = "check | a:empty-main | b:println | c:private-ctor | d:interface-only"
            + " | e:no-sources | f:syntax-error";

    /** These two are driven by the teacher's configuration: their defaults measure nothing at all. */
    private static final Map<String, Map<String, Object>> CONFIGURED = Map.of(
            "project_structure", Map.of("required_files", List.of("README.md"), "forbidden_files", List.of("target/")),
            "text_count", Map.of("pattern", "System.out", "min_count", 0, "max_count", 5));

    private final CriteriaConfiguration config = new CriteriaConfiguration();

    @Test
    void javaMatrixOfEveryCatalogCheckOnTheMinimalSubmissions() {
        List<List<SourceFile>> submissions = List.of(
                List.of(file("Main.java", "package ar.edu.utn; public class Main { public static void main(String[] args) "
                        + "{ /* comments only */ } }")),
                List.of(file("Main.java", "public final class Main { private Main() {} public static void main(String[] a)"
                        + "{ System.out.println(\"x\"); } }")),
                List.of(file("Empty.java", "public class Empty { private Empty() {} }")),
                List.of(file("Shape.java", "package ar.edu.utn; public interface Shape { double area(); }")),
                List.of(file("README.md", "# Project"), file("pom.xml", "<project/>")),
                List.of(file("Main.java", "public class Main { public static void main(String[] args) { int x = ; }")));

        assertThat(matrix(ProgrammingLanguage.JAVA, submissions)).isEqualTo(String.join("\n",
                HEADER,
                "clear_naming | C | C | C | C | NA | NA",
                "error_handling | C | C | C | C | NA | C",
                "inheritance_polymorphism | C | C | C | C | NA | C",
                "no_dead_code | NA | NA | NA | NA | NA | NA",
                "no_debug_code | C | C | C | C | NA | C",
                "no_duplicated_code | C | C | C | C | NA | C",
                "project_structure | NA | NA | NA | NA | NA | NA",
                "project_structure[configured] | C | C | C | C | C | C",
                "required_endpoints | NA | NA | NA | NA | NA | NA",
                "short_functions | C | C | C | C | NA | NA",
                "single_responsibility | C | C | C | NA | NA | NA",
                "sql_clear_aliases | NA | NA | NA | NA | NA | NA",
                "sql_explicit_joins | NA | NA | NA | NA | NA | NA",
                "sql_forbidden_constructs | NA | NA | NA | NA | NA | NA",
                "sql_no_select_star | NA | NA | NA | NA | NA | NA",
                "sql_required_clauses | NA | NA | NA | NA | NA | NA",
                "student_tests | C | C | C | C | NA | C",
                "text_count | NA | NA | NA | NA | NA | NA",
                "text_count[configured] | C | C | C | C | C | C"));
    }

    @Test
    void csharpMatrixOfEveryCatalogCheckOnTheMinimalSubmissions() {
        List<List<SourceFile>> submissions = List.of(
                List.of(file("Main.cs", "public class Main { public static void Main() { } }")),
                List.of(file("Main.cs", "public class Main { public static void Main() { "
                        + "System.Console.WriteLine(\"x\"); } }")),
                List.of(file("Empty.cs", "public class Empty { private Empty() { } }")),
                List.of(file("Shape.cs", "namespace Demo { public interface Shape { double Area(); } }")),
                List.of(file("README.md", "# Project"), file("Demo.csproj", "<Project />")),
                List.of(file("Main.cs", "public class Main { public static void Main() { int x = ; } }")));

        assertThat(matrix(ProgrammingLanguage.CSHARP, submissions)).isEqualTo(String.join("\n",
                HEADER,
                "clear_naming | C | C | C | C | NA | PE",
                "error_handling | C | C | C | C | NA | PE",
                "inheritance_polymorphism | C | C | C | C | NA | PE",
                "no_dead_code | NA | NA | NA | NA | NA | PE",
                "no_debug_code | C | C | C | C | NA | PE",
                "no_duplicated_code | C | C | C | C | NA | C",
                "project_structure | NA | NA | NA | NA | NA | NA",
                "project_structure[configured] | C | C | C | C | C | C",
                "required_endpoints | NA | NA | NA | NA | NA | NA",
                "short_functions | C | C | C | C | NA | PE",
                "single_responsibility | C | C | C | NA | NA | PE",
                "sql_clear_aliases | NA | NA | NA | NA | NA | NA",
                "sql_explicit_joins | NA | NA | NA | NA | NA | NA",
                "sql_forbidden_constructs | NA | NA | NA | NA | NA | NA",
                "sql_no_select_star | NA | NA | NA | NA | NA | NA",
                "sql_required_clauses | NA | NA | NA | NA | NA | NA",
                "student_tests | C | C | C | C | NA | PE",
                "text_count | NA | NA | NA | NA | NA | NA",
                "text_count[configured] | C | C | C | C | C | C"));
    }

    @Test
    void javaScriptMatrixOfEveryCatalogCheckOnTheMinimalSubmissions() {
        List<List<SourceFile>> submissions = List.of(
                List.of(file("main.js", "function main() { /* comments only */ }")),
                List.of(file("main.js", "function main() { console.log('x'); }")),
                List.of(file("empty.js", "class Empty { constructor() {} }")),
                List.of(file("constants.js", "export const LIMIT = 1;")),
                List.of(file("README.md", "# Project"), file("package.json", "{}")),
                List.of(file("main.js", "function (")));

        assertThat(matrix(ProgrammingLanguage.JAVASCRIPT, submissions)).isEqualTo(String.join("\n",
                HEADER,
                "clear_naming | C | C | C | C | NA | NA",
                "error_handling | C | C | C | C | NA | C",
                "inheritance_polymorphism | C | C | C | C | NA | C",
                "no_dead_code | C | C | NA | NA | NA | NA",
                "no_debug_code | C | C | C | C | NA | C",
                "no_duplicated_code | C | C | C | C | NA | C",
                "project_structure | NA | NA | NA | NA | NA | NA",
                "project_structure[configured] | C | C | C | C | C | C",
                "required_endpoints | NA | NA | NA | NA | NA | NA",
                "short_functions | C | C | C | NA | NA | NA",
                "single_responsibility | NA | NA | C | NA | NA | NA",
                "sql_clear_aliases | NA | NA | NA | NA | NA | NA",
                "sql_explicit_joins | NA | NA | NA | NA | NA | NA",
                "sql_forbidden_constructs | NA | NA | NA | NA | NA | NA",
                "sql_no_select_star | NA | NA | NA | NA | NA | NA",
                "sql_required_clauses | NA | NA | NA | NA | NA | NA",
                "student_tests | C | C | C | C | NA | C",
                "text_count | NA | NA | NA | NA | NA | NA",
                "text_count[configured] | C | C | C | C | C | C"));
    }

    private String matrix(ProgrammingLanguage language, List<List<SourceFile>> submissions) {
        StringBuilder rows = new StringBuilder(HEADER);
        for (CriterionCheck check : config.allChecks().stream()
                .sorted(java.util.Comparator.comparing(value -> value.descriptor().id())).toList()) {
            String id = check.descriptor().id();
            row(rows, id, check, language, submissions, Map.of());
            if (CONFIGURED.containsKey(id)) {
                row(rows, id + "[configured]", check, language, submissions, CONFIGURED.get(id));
            }
        }
        return rows.toString();
    }

    private void row(StringBuilder rows, String label, CriterionCheck check, ProgrammingLanguage language,
            List<List<SourceFile>> submissions, Map<String, Object> overrides) {
        rows.append('\n').append(label);
        for (List<SourceFile> files : submissions) {
            rows.append(" | ").append(cell(check, language, files, overrides));
        }
    }

    private String cell(CriterionCheck check, ProgrammingLanguage language, List<SourceFile> files,
            Map<String, Object> overrides) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : check.descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        params.putAll(overrides);
        try {
            CriterionOutcome outcome = check.evaluate(new CheckInput(language, files, params));
            return switch (outcome.status()) {
                case COMPLETED -> "C";
                case NOT_APPLICABLE -> "NA";
                case ADVISORY_PENDING -> "AP";
                case PENDING -> "PE";
            };
        } catch (RuntimeException failure) {
            return "EX";
        }
    }

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
