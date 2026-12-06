package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the generic tree of a JSON or YAML text into a {@link RubricDocument}, enforcing the
 * closed schema: unknown fields, wrong types and out-of-range numbers are reported with the path
 * of the field. It does not know the catalog; that is the validator's job.
 */
@SuppressWarnings({
    "PMD.AtLeastOneConstructor",
    "PMD.AvoidDuplicateLiterals",
    "PMD.AvoidFieldNameMatchingMethodName",
    "PMD.CommentSize",
    "PMD.ReturnEmptyCollectionRatherThanNull"})
public final class RubricReader {

    /** Keys of the document root. */
    private static final Set<String> ROOT = Set.of("schema_version", "language", "base", "criteria");

    /** Keys of the base block. */
    private static final Set<String> BASE = Set.of("preset_name", "preset_version", "weights",
            "correctness_threshold", "style_checks");

    /** Keys of the base weights. */
    private static final Set<String> WEIGHTS = Set.of("correctness", "performance", "complexity", "style");

    /** Keys of the criteria block. */
    private static final Set<String> CRITERIA = Set.of("block_weight", "pending_policy", "items",
            "applicability_revision");

    /** Keys of one criterion. */
    private static final Set<String> ITEM = Set.of("criterion_id", "enabled", "importance", "exact_weight", "params",
            "component", "component_root", "component_language");

    /** Highest percentage. */
    private static final int HUNDRED = 100;

    /** Most criteria a rubric can list. */
    private static final int MAX_ITEMS = 40;

    /** Most style checks a rubric can list. */
    private static final int MAX_STYLE_CHECKS = 20;

    /** Highest preset version accepted. */
    private static final int MAX_PRESET_VERSION = 10_000;

    /**
     * Reads a rubric document.
     * @param tree the parsed JSON or YAML
     * @param issues where problems are reported
     * @return the document; fields that could not be read are null
     */
    public RubricDocument read(Object tree, Issues issues) {
        Map<String, Object> root = Tree.object(tree, "", ROOT, issues);
        if (root == null) {
            return null;
        }
        Integer version = Tree.integer(root.get("schema_version"), "schema_version", 1, Integer.MAX_VALUE, issues);
        ProgrammingLanguage language = language(root.get("language"), issues);
        RubricDocument.Base base = base(root.get("base"), issues);
        RubricDocument.Criteria criteria = criteria(root.get("criteria"), issues);
        return new RubricDocument(version, language, base, criteria);
    }

    private ProgrammingLanguage language(Object raw, Issues issues) {
        String name = Tree.text(raw, "language", issues);
        if (name == null) {
            return null;
        }
        return ProgrammingLanguage.fromStoredName(name).orElseGet(() -> {
            issues.error("language", IssueCode.UNKNOWN_VALUE, "El lenguaje '" + name + "' no existe",
                    Map.of("available", Arrays.stream(ProgrammingLanguage.values()).map(Enum::name).toList()));
            return null;
        });
    }

    private RubricDocument.Base base(Object raw, Issues issues) {
        if (raw == null) {
            return null;
        }
        Map<String, Object> map = Tree.object(raw, "base", BASE, issues);
        if (map == null) {
            return null;
        }
        return new RubricDocument.Base(
                Tree.text(map.get("preset_name"), "base.preset_name", issues),
                Tree.integer(map.get("preset_version"), "base.preset_version", 1, MAX_PRESET_VERSION, issues),
                weights(map.get("weights"), issues),
                Tree.integer(map.get("correctness_threshold"), "base.correctness_threshold", 0, HUNDRED, issues),
                styleChecks(map.get("style_checks"), issues));
    }

    private RubricDocument.Weights weights(Object raw, Issues issues) {
        if (raw == null) {
            return null;
        }
        Map<String, Object> map = Tree.object(raw, "base.weights", WEIGHTS, issues);
        if (map == null) {
            return null;
        }
        return new RubricDocument.Weights(weight(map, "correctness", issues), weight(map, "performance", issues),
                weight(map, "complexity", issues), weight(map, "style", issues));
    }

    private Integer weight(Map<String, Object> map, String key, Issues issues) {
        return Tree.integer(map.get(key), "base.weights." + key, 0, HUNDRED, issues);
    }

    private List<String> styleChecks(Object raw, Issues issues) {
        List<?> list = Tree.list(raw, "base.style_checks", issues);
        if (list == null) {
            return null;
        }
        if (list.size() > MAX_STYLE_CHECKS) {
            issues.error("base.style_checks", IssueCode.OUT_OF_RANGE, "Hay demasiados criterios de estilo",
                    Map.of("max", MAX_STYLE_CHECKS));
            return null;
        }
        List<String> ids = new ArrayList<>();
        for (int index = 0; index < list.size(); index++) {
            String id = Tree.text(list.get(index), "base.style_checks[" + index + "]", issues);
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    /**
     * Reads a criteria block on its own, as it is stored with a rubric.
     * @param tree the parsed block
     * @param issues where problems are reported
     * @return the block, or null if it is absent or invalid
     */
    public RubricDocument.Criteria readCriteria(Object tree, Issues issues) {
        return criteria(tree, issues);
    }

    private RubricDocument.Criteria criteria(Object raw, Issues issues) {
        if (raw == null) {
            return null;
        }
        Map<String, Object> map = Tree.object(raw, "criteria", CRITERIA, issues);
        if (map == null) {
            return null;
        }
        return new RubricDocument.Criteria(
                Tree.integer(map.get("block_weight"), "criteria.block_weight", 0, HUNDRED, issues),
                pendingPolicy(map.get("pending_policy"), issues),
                items(map.get("items"), issues),
                Tree.integer(map.get("applicability_revision"), "criteria.applicability_revision",
                        ApplicabilityRevision.LEGACY, ApplicabilityRevision.CURRENT, issues));
    }

    private PendingPolicy pendingPolicy(Object raw, Issues issues) {
        String name = Tree.text(raw, "criteria.pending_policy", issues);
        if (name == null) {
            return null;
        }
        return PendingPolicy.find(name).orElseGet(() -> {
            issues.error("criteria.pending_policy", IssueCode.UNKNOWN_VALUE,
                    "pending_policy debe ser HOLD o EXCLUDE",
                    Map.of("available", Arrays.stream(PendingPolicy.values()).map(Enum::name).toList()));
            return null;
        });
    }

    private List<RubricDocument.Item> items(Object raw, Issues issues) {
        List<?> list = Tree.list(raw, "criteria.items", issues);
        if (list == null) {
            return null;
        }
        if (list.size() > MAX_ITEMS) {
            issues.error("criteria.items", IssueCode.OUT_OF_RANGE, "Hay demasiados criterios",
                    Map.of("max", MAX_ITEMS));
            return null;
        }
        List<RubricDocument.Item> items = new ArrayList<>();
        for (int index = 0; index < list.size(); index++) {
            items.add(item(list.get(index), "criteria.items[" + index + "]", issues));
        }
        return items;
    }

    private RubricDocument.Item item(Object raw, String path, Issues issues) {
        Map<String, Object> map = Tree.object(raw, path, ITEM, issues);
        if (map == null) {
            return new RubricDocument.Item(null, null, null, null, null);
        }
        String componentLanguage = Tree.text(map.get("component_language"), path + ".component_language", issues);
        return new RubricDocument.Item(
                Tree.text(map.get("criterion_id"), path + ".criterion_id", issues),
                enabled(map.get("enabled"), path + ".enabled", issues),
                importance(map.get("importance"), path + ".importance", issues),
                exactWeight(map.get("exact_weight"), path + ".exact_weight", issues),
                params(map.get("params"), path + ".params", issues),
                Tree.text(map.get("component"), path + ".component", issues),
                Tree.text(map.get("component_root"), path + ".component_root", issues),
                componentLanguage == null ? null : ProgrammingLanguage.fromStoredName(componentLanguage)
                        .orElseGet(() -> {
                            issues.error(path + ".component_language", IssueCode.UNKNOWN_VALUE,
                                    "El lenguaje del componente no existe: " + componentLanguage);
                            return null;
                        }));
    }

    private Boolean enabled(Object raw, String path, Issues issues) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Boolean value)) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba true o false en '" + path + "'");
            return null;
        }
        return value;
    }

    private Importance importance(Object raw, String path, Issues issues) {
        String name = Tree.text(raw, path, issues);
        if (name == null) {
            return null;
        }
        return Importance.find(name).orElseGet(() -> {
            issues.error(path, IssueCode.UNKNOWN_VALUE, "La importancia debe ser LOW, MEDIUM o HIGH",
                    Map.of("available", Arrays.stream(Importance.values()).map(Enum::name).toList()));
            return null;
        });
    }

    private BigDecimal exactWeight(Object raw, String path, Issues issues) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba un número en '" + path + "'");
            return null;
        }
        // .nan y .inf son escalares YAML válidos que no se pueden convertir a decimal
        if (!(number instanceof BigDecimal) && (Double.isNaN(number.doubleValue())
                || Double.isInfinite(number.doubleValue()))) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba un número finito en '" + path + "'");
            return null;
        }
        BigDecimal value = new BigDecimal(number.toString());
        if (value.signum() <= 0 || value.compareTo(BigDecimal.valueOf(HUNDRED)) > 0) {
            issues.error(path, IssueCode.OUT_OF_RANGE, "El peso exacto debe ser mayor que 0 y hasta 100",
                    Map.of("min", 0, "max", HUNDRED));
            return null;
        }
        return value;
    }

    private Map<String, Object> params(Object raw, String path, Issues issues) {
        if (raw == null) {
            return null;
        }
        Map<String, Object> map = Tree.object(raw, path, null, issues);
        return map == null ? null : new LinkedHashMap<>(map);
    }
}
