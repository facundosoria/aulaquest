package ar.edu.utn.frc.tup.p4.criteria.eval;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Support of the Phase 0 golden reports: it builds the rubric that evaluates the whole catalog with
 * the default parameters, and renders a report as stable text so an assertion names exactly which
 * field changed. It reads the catalog and the descriptors; it never reimplements a criterion.
 */
public final class CriteriaGoldenFixture {

    /**
     * The eleven criteria the catalog had when the golden reports were written. The catalog grows with criteria
     * of other languages, which are not applicable here, so the rubric keeps measuring only these to leave the
     * reports line-for-line identical.
     */
    private static final java.util.Set<String> BASELINE = java.util.Set.of("short_functions", "single_responsibility",
            "clear_naming", "no_dead_code", "error_handling", "no_debug_code", "no_duplicated_code",
            "inheritance_polymorphism", "student_tests", "project_structure", "text_count");

    private CriteriaGoldenFixture() {
    }

    /**
     * A rubric with every original criterion of the catalog enabled, in catalog order, with the defaults
     * of each descriptor and the HOLD pending policy.
     * @param catalog the closed catalog
     * @return the rubric to evaluate
     */
    public static RubricDocument.Criteria fullCatalogRubric(CriteriaCatalog catalog) {
        List<RubricDocument.Item> items = catalog.ids().stream().filter(BASELINE::contains)
                .map(id -> item(catalog, id)).toList();
        return new RubricDocument.Criteria(50, PendingPolicy.HOLD, items);
    }

    /**
     * One line per field of the report and one line per criterion, in evaluation order.
     * @param report the report to render
     * @return the stable text
     */
    public static String render(CriteriaReport report) {
        StringBuilder text = new StringBuilder();
        text.append("state=").append(report.state())
                .append(" score=").append(report.score())
                .append(" counted=").append(report.countedWeight())
                .append(" policy=").append(report.policy());
        for (CriterionResult result : report.results()) {
            text.append('\n').append(result.criterionId())
                    .append(" | name=").append(result.name())
                    .append(" | status=").append(result.status())
                    .append(" | score=").append(result.score())
                    .append(" | weight=").append(result.weightInBlock())
                    .append(" | coverage=").append(result.coverage())
                    .append(" | findings=").append(result.totalFindings())
                    .append(" | measures=").append(measures(result.measures()))
                    .append(" | tool=").append(result.tool())
                    .append(" | reason=").append(result.reason() == null ? "-" : result.reason())
                    .append(" | evidence=").append(evidence(result.evidence()));
        }
        return text.toString();
    }

    /**
     * Reads a golden file of the criteria reports as UTF-8. Line endings are normalized to {@code \n}
     * because the repository checks text files out with the platform ending ({@code core.autocrlf}).
     * @param name file name inside {@code golden/criteria}
     * @return the exact text the report must produce
     */
    public static String read(String name) {
        try (InputStream stream = CriteriaGoldenFixture.class.getResourceAsStream("/golden/criteria/" + name)) {
            if (stream == null) {
                throw new IllegalStateException("Missing golden file: " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static RubricDocument.Item item(CriteriaCatalog catalog, String id) {
        CriterionCheck check = catalog.find(id).orElseThrow();
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : check.descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        return new RubricDocument.Item(id, true, Importance.MEDIUM, null, params);
    }

    private static String measures(Map<String, String> measures) {
        return measures.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining(","));
    }

    private static String evidence(List<Evidence> evidence) {
        return evidence.stream()
                .map(item -> item.file() + ":" + item.line() + " " + item.rule() + " " + item.message())
                .collect(Collectors.joining(" ;; "));
    }
}
