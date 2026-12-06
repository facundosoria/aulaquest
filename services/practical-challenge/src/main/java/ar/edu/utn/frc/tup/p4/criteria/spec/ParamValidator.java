package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Validates the parameters a rubric sets for a criterion against the typed specification of the
 * criterion, and fills in the defaults of the ones it leaves out.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
final class ParamValidator {

    /**
     * Validates the parameters of one criterion.
     * @param descriptor the criterion
     * @param raw the parameters as written, or null when there are none
     * @param path path of the parameters in the document
     * @param issues where problems are reported
     * @return every parameter of the criterion with a valid value or its default
     */
    Map<String, Object> validate(CriterionDescriptor descriptor, Map<String, Object> raw, String path,
            Issues issues) {
        Map<String, Object> given = raw == null ? Map.of() : raw;
        given.keySet().stream().filter(key -> descriptor.param(key).isEmpty()).forEach(key ->
                issues.error(Tree.join(path, key), IssueCode.UNKNOWN_PARAM,
                        "El criterio '" + descriptor.id() + "' no tiene el parámetro '" + key + "'",
                        Map.of("allowed", descriptor.params().stream().map(ParamSpec::id).toList())));
        Map<String, Object> result = new LinkedHashMap<>();
        for (ParamSpec spec : descriptor.params()) {
            Object value = given.containsKey(spec.id())
                    ? read(spec, given.get(spec.id()), Tree.join(path, spec.id()), issues)
                    : spec.defaultValue();
            result.put(spec.id(), value == null ? spec.defaultValue() : value);
        }
        return result;
    }

    private Object read(ParamSpec spec, Object raw, String path, Issues issues) {
        if (raw == null) {
            issues.error(path, IssueCode.INVALID_TYPE, "El parámetro '" + spec.id() + "' no puede ser nulo");
            return null;
        }
        return switch (spec.type()) {
            case INTEGER -> integer(spec, raw, path, issues);
            case DECIMAL -> decimal(spec, raw, path, issues);
            case BOOLEAN -> bool(raw, path, issues);
            case TEXT -> text(spec, raw, path, issues);
            case TEXT_LIST -> list(spec, raw, path, issues);
        };
    }

    private Object integer(ParamSpec spec, Object raw, String path, Issues issues) {
        BigInteger value = Tree.wholeNumber(raw);
        if (value == null) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba un número entero en '" + path + "'");
            return null;
        }
        return inRange(spec, new BigDecimal(value), path, issues) ? (Object) value.intValue() : null;
    }

    private Object decimal(ParamSpec spec, Object raw, String path, Issues issues) {
        if (!(raw instanceof Number)) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba un número en '" + path + "'");
            return null;
        }
        BigDecimal value = new BigDecimal(raw.toString());
        return inRange(spec, value, path, issues) ? value : null;
    }

    private Object bool(Object raw, String path, Issues issues) {
        if (!(raw instanceof Boolean)) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba true o false en '" + path + "'");
            return null;
        }
        return raw;
    }

    private Object text(ParamSpec spec, Object raw, String path, Issues issues) {
        if (!(raw instanceof String value)) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba un texto en '" + path + "'");
            return null;
        }
        if (!inRange(spec, BigDecimal.valueOf(value.length()), path, issues)) {
            return null;
        }
        if (!spec.allowed().isEmpty() && !spec.allowed().contains(value)) {
            issues.error(path, IssueCode.UNKNOWN_VALUE, "El valor de '" + path + "' no es uno de los permitidos",
                    Map.of("allowed", spec.allowed()));
            return null;
        }
        return value;
    }

    private Object list(ParamSpec spec, Object raw, String path, Issues issues) {
        if (!(raw instanceof List<?> items)) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba una lista en '" + path + "'");
            return null;
        }
        if (!inRange(spec, BigDecimal.valueOf(items.size()), path, issues)) {
            return null;
        }
        List<String> values = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            String item = Tree.text(items.get(index), path + "[" + index + "]", issues);
            if (item != null) {
                values.add(item);
            }
        }
        return List.copyOf(values);
    }

    private boolean inRange(ParamSpec spec, BigDecimal value, String path, Issues issues) {
        boolean tooLow = spec.min() != null && value.compareTo(spec.min()) < 0;
        boolean tooHigh = spec.max() != null && value.compareTo(spec.max()) > 0;
        if (tooLow || tooHigh) {
            Map<String, Object> limits = new LinkedHashMap<>();
            if (spec.min() != null) {
                limits.put("min", spec.min());
            }
            if (spec.max() != null) {
                limits.put("max", spec.max());
            }
            issues.error(path, IssueCode.OUT_OF_RANGE, "'" + path + "' está fuera de los límites", limits);
            return false;
        }
        return true;
    }
}
