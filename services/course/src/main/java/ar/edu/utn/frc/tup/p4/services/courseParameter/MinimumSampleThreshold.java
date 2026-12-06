package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/** Minimum sample count for showing an average, read from organization-effective PAR-18. */
@Component
@SuppressWarnings("PMD.CommentSize")
public class MinimumSampleThreshold {

    /** Backoffice key of the minimum. */
    static final String PARAMETER_KEY = "PAR-18";

    /** Minimum that hides every average when PAR-18 is unknown. */
    static final int HIDE_ALL = Integer.MAX_VALUE;

    /** Records why the minimum could not be read. */
    private static final Logger LOG = LoggerFactory.getLogger(MinimumSampleThreshold.class);

    /** Shared cache of organization-effective Backoffice parameters. */
    private final BackofficeParameterCache parameters;

    /**
     * Creates the threshold reader.
     *
     * @param parameterCache organization-effective Backoffice parameters
     */
    public MinimumSampleThreshold(BackofficeParameterCache parameterCache) {
        this.parameters = parameterCache;
    }

    /**
     * Tells whether a group is large enough to show its average.
     *
     * @param organizationId organization that owns the cohort
     * @param students students included in the average
     * @return true when the group reaches its organization's PAR-18
     */
    public boolean isReachedBy(UUID organizationId, long students) {
        return students >= minimumStudents(organizationId);
    }

    private int minimumStudents(UUID organizationId) {
        if (organizationId == null) {
            LOG.warn("PAR-18 has no organization context; averages stay hidden");
            return HIDE_ALL;
        }
        try {
            BackofficeParameterResponse parameter = parameters.getEffective(organizationId, PARAMETER_KEY)
                    .orElse(null);
            Integer minimum = parameter == null ? null : toPositiveInt(parameter.getValue());
            if (minimum == null) {
                LOG.warn("PAR-18 has no usable value for organization {}; averages stay hidden", organizationId);
                return HIDE_ALL;
            }
            return minimum;
        } catch (RuntimeException unavailable) {
            LOG.warn("Could not read PAR-18 for organization {}; averages stay hidden", organizationId, unavailable);
            return HIDE_ALL;
        }
    }

    private static Integer toPositiveInt(Object value) {
        Object raw = value;
        if (raw instanceof Map<?, ?> fields && fields.size() == 1) {
            raw = fields.values().iterator().next();
        }
        Integer minimum = null;
        if (raw instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue())) {
            minimum = number.intValue();
        } else if (raw instanceof String text) {
            minimum = parse(text);
        }
        return minimum != null && minimum > 0 ? minimum : null;
    }

    private static Integer parse(String text) {
        try {
            return Integer.valueOf(text.trim());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }
}
