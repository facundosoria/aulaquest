package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns the text of a rubric (JSON or YAML) into a generic tree and a rubric document back into
 * the same trees or into YAML. Parsing is defensive: the size, the nesting and the aliases are
 * bounded, duplicated keys are refused, and YAML is read with the safe constructor, which can only
 * build maps, lists and scalars.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class RubricCodec {

    /** Largest text accepted, in characters. */
    public static final int MAX_CHARACTERS = 64 * 1024;

    /** Deepest nesting accepted. */
    private static final int MAX_DEPTH = 20;

    /** Longest parser message shown to the author. */
    private static final int MAX_MESSAGE = 160;

    /** Spaces per YAML indentation level. */
    private static final int INDENT = 2;

    /** Strict JSON reader. */
    private final JsonMapper json = JsonMapper.builder(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(MAX_DEPTH)
                    .maxStringLength(MAX_CHARACTERS).maxDocumentLength(MAX_CHARACTERS).build())
            .build()).enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).build();

    /**
     * Format of the text of a rubric.
     */
    public enum Format {

        /** JSON text. */
        JSON,

        /** YAML text. */
        YAML
    }

    /**
     * Parses the text of a rubric.
     * @param text the JSON or YAML text
     * @param format the format of the text
     * @param issues where a syntax problem is reported
     * @return the generic tree, or null if the text could not be read
     */
    public Object parse(String text, Format format, Issues issues) {
        if (text == null || text.isBlank()) {
            issues.error("", IssueCode.UNREADABLE, "El documento está vacío");
            return null;
        }
        if (text.length() > MAX_CHARACTERS) {
            issues.error("", IssueCode.UNREADABLE, "El documento supera " + MAX_CHARACTERS + " caracteres",
                    Map.of("max", MAX_CHARACTERS));
            return null;
        }
        try {
            return format == Format.YAML ? yaml().load(text) : json.readValue(text, Object.class);
        } catch (MarkedYAMLException failure) {
            issues.error("", IssueCode.UNREADABLE, "YAML inválido en la línea "
                    + (failure.getProblemMark() == null ? "?" : failure.getProblemMark().getLine() + 1),
                    Map.of("line", failure.getProblemMark() == null ? 0 : failure.getProblemMark().getLine() + 1));
            return null;
        } catch (YAMLException | java.io.IOException failure) {
            issues.error("", IssueCode.UNREADABLE, format + " inválido: " + firstLine(failure.getMessage()));
            return null;
        }
    }

    /**
     * Writes a rubric document as an ordered tree with the keys of the schema.
     * @param document the document
     * @return the tree, ready to be serialized as JSON or YAML
     */
    public Map<String, Object> toTree(RubricDocument document) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema_version", document.schemaVersion());
        root.put("language", document.language().name());
        root.put("base", baseTree(document.base()));
        if (document.criteria() != null) {
            root.put("criteria", criteriaTree(document.criteria()));
        }
        return root;
    }

    /**
     * Writes a rubric document as YAML.
     * @param document the document
     * @return the YAML text
     */
    public String toYaml(RubricDocument document) {
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setIndent(INDENT);
        options.setAllowUnicode(true);
        options.setSplitLines(false);
        return new Yaml(options).dump(toTree(document));
    }

    /**
     * Writes a tree as compact JSON, with the keys in the order the tree has them.
     * @param tree the tree
     * @return the JSON text
     * @throws IllegalStateException if the tree cannot be written
     */
    public String toJson(Map<String, Object> tree) {
        try {
            return json.writeValueAsString(tree);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("A rubric tree could not be written as JSON", failure);
        }
    }

    private Yaml yaml() {
        LoaderOptions options = new LoaderOptions();
        options.setMaxAliasesForCollections(0);
        options.setAllowRecursiveKeys(false);
        options.setAllowDuplicateKeys(false);
        options.setNestingDepthLimit(MAX_DEPTH);
        options.setCodePointLimit(MAX_CHARACTERS);
        return new Yaml(new SafeConstructor(options), new org.yaml.snakeyaml.representer.Representer(
                new DumperOptions()), new DumperOptions(), options);
    }

    private Map<String, Object> baseTree(RubricDocument.Base base) {
        Map<String, Object> tree = new LinkedHashMap<>();
        if (base.presetName() != null) {
            tree.put("preset_name", base.presetName());
        }
        if (base.presetVersion() != null) {
            tree.put("preset_version", base.presetVersion());
        }
        Map<String, Object> weights = new LinkedHashMap<>();
        weights.put("correctness", base.weights().correctness());
        weights.put("performance", base.weights().performance());
        weights.put("complexity", base.weights().complexity());
        weights.put("style", base.weights().style());
        tree.put("weights", weights);
        if (base.correctnessThreshold() != null) {
            tree.put("correctness_threshold", base.correctnessThreshold());
        }
        if (base.styleChecks() != null) {
            tree.put("style_checks", List.copyOf(base.styleChecks()));
        }
        return tree;
    }

    /**
     * Writes a criteria block as an ordered tree with the keys of the schema.
     * @param criteria the block
     * @return the tree
     */
    public Map<String, Object> criteriaTree(RubricDocument.Criteria criteria) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("block_weight", criteria.blockWeight());
        tree.put("pending_policy", (criteria.pendingPolicy() == null ? PendingPolicy.HOLD
                : criteria.pendingPolicy()).name());
        List<Object> items = new ArrayList<>();
        if (criteria.items() != null) {
            criteria.items().forEach(item -> items.add(itemTree(item)));
        }
        tree.put("items", items);
        if (criteria.applicabilityRevision() != null) {
            tree.put("applicability_revision", criteria.applicabilityRevision());
        }
        return tree;
    }

    private Map<String, Object> itemTree(RubricDocument.Item item) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("criterion_id", item.criterionId());
        tree.put("enabled", item.enabled() == null || item.enabled());
        if (item.exactWeight() != null) {
            tree.put("exact_weight", plain(item.exactWeight()));
        } else if (item.importance() != null) {
            tree.put("importance", item.importance().name());
        }
        if (item.component() != null) {
            tree.put("component", item.component());
            if (item.componentRoot() != null) {
                tree.put("component_root", item.componentRoot());
            }
            if (item.componentLanguage() != null) {
                tree.put("component_language", item.componentLanguage().name());
            }
        }
        if (item.params() != null && !item.params().isEmpty()) {
            Map<String, Object> params = new LinkedHashMap<>();
            item.params().forEach((key, value) -> params.put(key, value instanceof BigDecimal decimal
                    ? plain(decimal) : value));
            tree.put("params", params);
        }
        return tree;
    }

    private Object plain(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() <= 0 ? (Object) stripped.toBigIntegerExact().longValue() : stripped.doubleValue();
    }

    private String firstLine(String message) {
        if (message == null) {
            return "formato incorrecto";
        }
        int end = message.indexOf('\n');
        String line = end < 0 ? message : message.substring(0, end);
        return line.length() > MAX_MESSAGE ? line.substring(0, MAX_MESSAGE) : line;
    }
}
