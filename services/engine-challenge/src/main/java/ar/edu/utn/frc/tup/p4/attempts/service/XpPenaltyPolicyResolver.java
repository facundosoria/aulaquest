package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.model.XpPenaltySettings;
import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Resolves the {@code t03.xp_penalty.*} cohort values into a policy.
 * Anything but a complete, valid, enabled policy disables it; an
 * enabled but broken one is also reported.
 */
@Component
public class XpPenaltyPolicyResolver {
    /** Log of incomplete policies. */
    private static final Logger LOGGER = LoggerFactory.getLogger(XpPenaltyPolicyResolver.class);
    /** Counter of openings that found an incomplete policy. */
    static final String INCOMPLETE_METRIC = "engine.xp_penalty.policy_incomplete";

    /** Metrics registry. */
    private final MeterRegistry meters;

    /** Creates the resolver.
     * @param registry metrics registry
     */
    public XpPenaltyPolicyResolver(MeterRegistry registry) {
        meters = registry;
    }

    /** Resolves the policy for one cohort.
     * @param parameters cohort-effective Courses values
     * @param courseId cohort, for the warning
     * @return the frozen settings, disabled unless complete and enabled
     */
    public XpPenaltySettings resolve(CourseParameters parameters, UUID courseId) {
        Map<String, Object> values = parameters.optionalValues();
        if (ParameterCatalog.XP_PENALTY_KEYS.stream().noneMatch(values::containsKey)) {
            return XpPenaltySettings.disabled();
        }
        Object enabled = values.get(ParameterCatalog.XP_PENALTY_ENABLED_KEY);
        if (Boolean.FALSE.equals(enabled)) {
            return XpPenaltySettings.disabled();
        }
        List<String> invalid = new ArrayList<>();
        if (!Boolean.TRUE.equals(enabled)) {
            invalid.add(ParameterCatalog.XP_PENALTY_ENABLED_KEY);
        }
        Integer perRetry = percent(values, ParameterCatalog.XP_PENALTY_PER_RETRY_KEY, invalid);
        Integer perLifeLost = percent(values, ParameterCatalog.XP_PENALTY_PER_LIFE_LOST_KEY, invalid);
        Integer perRecovery = percent(values, ParameterCatalog.XP_PENALTY_PER_RECOVERY_KEY, invalid);
        Integer max = percent(values, ParameterCatalog.XP_PENALTY_MAX_KEY, invalid);
        if (!invalid.isEmpty()) {
            LOGGER.warn("XP_PENALTY_POLICY_INCOMPLETE courseId={} keys={}", courseId, invalid);
            meters.counter(INCOMPLETE_METRIC).increment();
            return XpPenaltySettings.disabled();
        }
        return new XpPenaltySettings(true, perRetry, perLifeLost, perRecovery, max);
    }

    private static Integer percent(Map<String, Object> values, String key, List<String> invalid) {
        if (values.get(key) instanceof Number number && number.doubleValue() == number.intValue()
                && number.intValue() >= 0 && number.intValue() <= ParameterCatalog.MAX_PERCENT) {
            return number.intValue();
        }
        invalid.add(key);
        return null;
    }
}
