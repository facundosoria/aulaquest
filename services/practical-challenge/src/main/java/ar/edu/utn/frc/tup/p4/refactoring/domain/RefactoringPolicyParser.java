package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads the hidden {@code tests/refactoring.yml} manifest into a
 * {@link RefactoringPolicy}. It checks the shape and the thresholds only; the
 * baseline values are never read from here.
 */
@SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
public final class RefactoringPolicyParser {

    /** Policy version this parser understands. */
    private static final int SCHEMA_VERSION = RefactoringPolicy.SCHEMA_VERSION;

    /** Maximum accepted percentage threshold. */
    private static final BigDecimal MAX_PERCENTAGE = BigDecimal.valueOf(100);

    private RefactoringPolicyParser() {
    }

    /**
     * Parses a policy manifest.
     * @param yaml the file content
     * @return the policy
     * @throws InvalidRefactoringPolicyException when the manifest is not valid
     */
    public static RefactoringPolicy parse(String yaml) {
        List<String> problems = new ArrayList<>();
        Map<?, ?> root = load(yaml, problems);
        if (root == null) {
            throw new InvalidRefactoringPolicyException(problems);
        }
        requireSchemaVersion(root.get("schema_version"), problems);
        requireType(root.get("type"), problems);
        Map<?, ?> behavior = mapping(root.get("behavior"), "behavior", problems);
        requireTrue(behavior, "require_all_regression_tests_pass", problems);
        Map<?, ?> maintainability = mapping(root.get("maintainability"), "maintainability", problems);
        requireTrue(maintainability, "require_improvement", problems);
        Map<?, ?> complexity = mapping(maintainability.get("complexity"), "maintainability.complexity", problems);
        BigDecimal minComplexity = percentage(complexity.get("min_improvement_pct"),
                "maintainability.complexity.min_improvement_pct", problems);
        Map<?, ?> style = mapping(maintainability.get("style"), "maintainability.style", problems);
        BigDecimal maxStyle = percentage(style.get("max_regression_pct"),
                "maintainability.style.max_regression_pct", problems);
        if (!problems.isEmpty()) {
            throw new InvalidRefactoringPolicyException(problems);
        }
        return new RefactoringPolicy(minComplexity, maxStyle);
    }

    private static Map<?, ?> load(String yaml, List<String> problems) {
        if (yaml == null || yaml.isBlank()) {
            problems.add("the policy manifest is empty");
            return null;
        }
        try {
            Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
            if (loaded instanceof Map<?, ?> map) {
                return map;
            }
            problems.add("the policy manifest must be a YAML mapping");
        } catch (YAMLException malformed) {
            problems.add("the policy manifest is not valid YAML");
        }
        return null;
    }

    private static void requireSchemaVersion(Object value, List<String> problems) {
        if (!(value instanceof Number number) || number.doubleValue() != SCHEMA_VERSION) {
            problems.add("schema_version must be " + SCHEMA_VERSION);
        }
    }

    private static void requireType(Object value, List<String> problems) {
        if (!(value instanceof String text) || !ChallengeType.REFACTORING.name().equals(
                text.trim().toUpperCase(Locale.ROOT))) {
            problems.add("type must be REFACTORING");
        }
    }

    private static Map<?, ?> mapping(Object value, String field, List<String> problems) {
        if (value instanceof Map<?, ?> map) {
            return map;
        }
        problems.add(field + " must be a mapping");
        return Map.of();
    }

    private static boolean requireTrue(Map<?, ?> parent, String field, List<String> problems) {
        Object value = parent.get(field);
        if (value instanceof Boolean flag) {
            if (flag) {
                return true;
            }
            problems.add(field + " must be true");
            return false;
        }
        problems.add(field + " must be true");
        return false;
    }

    private static BigDecimal percentage(Object value, String field, List<String> problems) {
        BigDecimal parsed;
        try {
            parsed = number(value);
        } catch (NumberFormatException nonFinite) {
            problems.add(field + " must be a finite number");
            return BigDecimal.ZERO;
        }
        if (parsed == null) {
            problems.add(field + " must be a number");
            return BigDecimal.ZERO;
        }
        if (parsed.signum() < 0 || parsed.compareTo(MAX_PERCENTAGE) > 0) {
            problems.add(field + " must be between 0 and 100");
        }
        return parsed;
    }

    private static BigDecimal number(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof BigInteger integer) {
            return new BigDecimal(integer);
        }
        if (value instanceof Integer || value instanceof Long) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }
        if (value instanceof Double decimal) {
            if (!Double.isFinite(decimal)) {
                throw new NumberFormatException("non-finite number");
            }
            return new BigDecimal(decimal.toString());
        }
        if (value instanceof Float decimal) {
            if (!Float.isFinite(decimal)) {
                throw new NumberFormatException("non-finite number");
            }
            return new BigDecimal(decimal.toString());
        }
        return null;
    }
}
