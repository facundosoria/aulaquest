package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Single place that maps a stage-1 feedback message key to its stable error code and to the
 * names of its parameters. The positional {@code message_args} of an item are given names
 * here, so the front can branch on the code and read the values without parsing text.
 * A key that is not mapped, or whose arguments do not match the declared arity, has no code.
 */
@SuppressWarnings("PMD.CommentSize")
public final class FeedbackCodes {

    /** Mapped message keys, in declaration order. */
    private static final Map<String, Mapping> MAPPINGS = Map.ofEntries(
            Map.entry("feedback.environment", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_ENVIRONMENT_ERROR)),
            Map.entry("feedback.pending", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_PENDING)),
            Map.entry("feedback.allCasesPassed", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_ALL_CASES_PASSED,
                    new Param("total", true))),
            Map.entry("feedback.case.failed", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_CASE_FAILED,
                    new Param("caseName", false))),
            Map.entry("feedback.case.moreFailed", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_MORE_CASES_FAILED,
                    new Param("count", true))),
            Map.entry("feedback.performance", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_PERFORMANCE,
                    new Param("score", true), new Param("averageMs", true))),
            Map.entry("feedback.noChanges", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_NO_CHANGES)),
            Map.entry("feedback.bugFix.fixed", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_BUG_FIXED,
                    new Param("required", true))),
            Map.entry("feedback.bugFix.notFixed", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_BUG_NOT_FIXED,
                    new Param("required", true), new Param("fixed", true))),
            Map.entry("feedback.bugFix.regressions",
                    Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_BUG_FIX_REGRESSIONS, new Param("count", true))),
            Map.entry("feedback.refactoring.behaviorPreserved",
                    Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_REFACTORING_BEHAVIOR_PRESERVED,
                            new Param("passed", true), new Param("total", true))),
            Map.entry("feedback.refactoring.behaviorBroken",
                    Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_REFACTORING_BEHAVIOR_BROKEN,
                            new Param("passed", true), new Param("total", true))),
            Map.entry("feedback.refactoring.maintainabilityImproved",
                    Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_REFACTORING_MAINTAINABILITY_IMPROVED,
                            new Param("minImprovement", true))),
            Map.entry("feedback.refactoring.maintainabilityNotImproved",
                    Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_REFACTORING_MAINTAINABILITY_NOT_IMPROVED,
                            new Param("minImprovement", true))),
            Map.entry("feedback.styleDeduction", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_STYLE_DEDUCTION,
                    new Param("score", true), new Param("weight", true), new Param("points", true))),
            Map.entry("feedback.correctnessGate", Mapping.of(PracticalErrorCode.PRACTICAL_FEEDBACK_CORRECTNESS_GATE,
                    new Param("score", true), new Param("minimum", true))));

    private FeedbackCodes() {
    }

    /**
     * Resolves the code and the named parameters of a feedback message.
     * @param messageKey the stable translation key, may be null
     * @param messageArgs the positional arguments of the message, may be null
     * @return the code and params, or empty when the key is not mapped or the arity does not match
     */
    public static Optional<Coded> resolve(String messageKey, List<Object> messageArgs) {
        Mapping mapping = messageKey == null ? null : MAPPINGS.get(messageKey);
        List<Object> args = messageArgs == null ? List.of() : messageArgs;
        if (mapping == null || mapping.params().size() != args.size()) {
            return Optional.empty();
        }
        Map<String, Object> params = new LinkedHashMap<>();
        for (int index = 0; index < args.size(); index++) {
            Object value = args.get(index);
            if (value == null) {
                return Optional.empty();
            }
            Param param = mapping.params().get(index);
            params.put(param.name(), param.numeric() ? asNumber(value) : value.toString());
        }
        return Optional.of(new Coded(mapping.code().code(), Map.copyOf(params)));
    }

    private static Object asNumber(Object value) {
        if (value instanceof Number) {
            return value;
        }
        try {
            BigDecimal number = new BigDecimal(value.toString().trim());
            return number.scale() <= 0 ? (Object) number.longValueExact() : number;
        } catch (NumberFormatException | ArithmeticException notNumeric) {
            return value.toString();
        }
    }

    /**
     * Resolved code of a feedback item.
     * @param code the stable code, see {@link PracticalErrorCode}
     * @param params the named parameters, keys in camelCase
     */
    public record Coded(String code, Map<String, Object> params) {
    }

    /**
     * Name of a positional argument and whether it is numeric.
     * @param name the camelCase param name
     * @param numeric true when the value is exposed as a number
     */
    private record Param(String name, boolean numeric) {
    }

    /**
     * Code and ordered params of one message key.
     * @param code the stable code
     * @param params the params, in argument order
     */
    private record Mapping(PracticalErrorCode code, List<Param> params) {

        static Mapping of(PracticalErrorCode code, Param... params) {
            return new Mapping(code, List.of(params));
        }
    }
}
