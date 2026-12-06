package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Resolves the minimum CSAT sample size from PAR-18 (HU14 / D-08).
 * Falls back to 5 if missing or non-positive.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class MinimumSampleProviderImpl implements MinimumSampleProvider {

    /** Parameter key for minimum survey sample under PAR-18. */
    public static final String MINIMUM_SAMPLE_PARAMETER_KEY = "PAR-18";

    /** Default fallback minimum sample size. */
    public static final int DEFAULT_MINIMUM_SAMPLE = 5;

    /** Service accessing global parameters. */
    private final GlobalParameterService globalParameterService;

    /**
     * {@inheritDoc}
     */
    @Override
    public int getMinimumSample() {
        return resolve(() -> globalParameterService.findByKey(MINIMUM_SAMPLE_PARAMETER_KEY));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getMinimumSample(final UUID organizationId) {
        return resolve(() -> globalParameterService.findByKeyForOrganization(
                MINIMUM_SAMPLE_PARAMETER_KEY, organizationId));
    }

    private int resolve(final Supplier<ParameterResponseDto> reader) {
        try {
            final ParameterResponseDto parameter = reader.get();
            final Object value = parameter != null ? parameter.getValue() : null;
            final Integer parsed = parseSampleValue(value);
            if (parsed != null) {
                return parsed;
            }
            log.warn("{} holds an invalid minimum sample '{}', using default {}",
                    MINIMUM_SAMPLE_PARAMETER_KEY, value, DEFAULT_MINIMUM_SAMPLE);
        } catch (ParameterNotFoundException e) {
            log.debug("{} not configured, using default {}", MINIMUM_SAMPLE_PARAMETER_KEY, DEFAULT_MINIMUM_SAMPLE);
        } catch (Exception e) {
            log.warn("Failed to read {}, using default {}: {}",
                    MINIMUM_SAMPLE_PARAMETER_KEY, DEFAULT_MINIMUM_SAMPLE, e.getMessage());
        }
        return DEFAULT_MINIMUM_SAMPLE;
    }

    private Integer parseSampleValue(final Object value) {
        if (value instanceof Number minimum && minimum.intValue() > 0) {
            return minimum.intValue();
        }
        if (value instanceof String str) {
            try {
                final int parsed = Integer.parseInt(str.trim());
                if (parsed > 0) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
