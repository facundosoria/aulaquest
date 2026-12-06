package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortParameterOverride;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortParameterOverrideRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Resolves organization-effective COURSE parameters and cohort overrides. */
@Service
@SuppressWarnings({"PMD.CommentRequired", "PMD.CommentSize"})
public class CourseParameterResolver {

    private final BackofficeParameterCache defaults;
    private final CourseCohortParameterOverrideRepository overrideRepository;
    private final CourseCohortRepository cohortRepository;

    /**
     * Creates the parameter resolver.
     *
     * @param parameterCache organization-effective Backoffice values
     * @param cohortOverrides cohort-owned overrides
     * @param cohorts repository used to resolve an owning organization for background work
     */
    public CourseParameterResolver(BackofficeParameterCache parameterCache,
            CourseCohortParameterOverrideRepository cohortOverrides,
            CourseCohortRepository cohorts) {
        defaults = parameterCache;
        overrideRepository = cohortOverrides;
        cohortRepository = cohorts;
    }

    /**
     * Resolves one known COURSE key, or returns empty when it is not enabled for cohort overrides.
     *
     * @param cohortId owning cohort
     * @param key parameter key
     * @return effective value and optional cohort override
     */
    @Transactional(readOnly = true)
    public Optional<ResolvedCourseParameter> resolve(UUID cohortId, String key) {
        UUID organizationId = organizationFor(cohortId);
        return defaults.get(organizationId, key)
                .map(parameter -> resolve(parameter, findOverride(cohortId, key)));
    }

    /**
     * Resolves every currently active COURSE key, excluding orphaned overrides.
     *
     * @param cohortId owning cohort
     * @return effective values by key
     */
    @Transactional(readOnly = true)
    public Map<String, ResolvedCourseParameter> resolveAll(UUID cohortId) {
        UUID organizationId = organizationFor(cohortId);
        Map<String, CourseCohortParameterOverride> overrides = overrideRepository
                .findAllByCourseCohortId(cohortId).stream()
                .collect(Collectors.toMap(CourseCohortParameterOverride::getParamKey, Function.identity()));
        Map<String, ResolvedCourseParameter> resolved = new LinkedHashMap<>();
        for (BackofficeParameterResponse parameter : defaults.getAll(organizationId)) {
            resolved.put(parameter.getKey(), resolve(parameter, overrides.get(parameter.getKey())));
        }
        return resolved;
    }

    /**
     * Reads an integer parameter without synthesizing a fallback value.
     *
     * @param cohortId owning cohort
     * @param key parameter key
     * @param minimum inclusive minimum
     * @param maximum inclusive maximum
     * @return configured integer
     */
    @Transactional(readOnly = true)
    public int getInteger(UUID cohortId, String key, int minimum, int maximum) {
        if (minimum > maximum) {
            throw new IllegalArgumentException("Invalid integer parameter range");
        }
        Object value = resolve(cohortId, key).map(ResolvedCourseParameter::value)
                .orElseThrow(() -> unavailable(key));
        if (value instanceof Number number) {
            long integer = number.longValue();
            if (number.doubleValue() == integer && integer >= minimum && integer <= maximum) {
                return (int) integer;
            }
        }
        throw unavailable(key);
    }

    /**
     * Reads a boolean parameter without synthesizing a fallback value.
     *
     * @param cohortId owning cohort
     * @param key parameter key
     * @return configured boolean
     */
    @Transactional(readOnly = true)
    public boolean getBoolean(UUID cohortId, String key) {
        Object value = resolve(cohortId, key).map(ResolvedCourseParameter::value)
                .orElseThrow(() -> unavailable(key));
        if (value instanceof Boolean configured) {
            return configured;
        }
        throw unavailable(key);
    }

    private UUID organizationFor(UUID cohortId) {
        UUID requestOrganization = OrganizationScope.current();
        if (requestOrganization != null) {
            return requestOrganization;
        }
        CourseCohort cohort = cohortRepository.findUnscopedById(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cohort not found"));
        UUID organizationId = cohort.getOrganizationId();
        if (organizationId == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Cohort organization is unavailable");
        }
        return organizationId;
    }

    private CourseCohortParameterOverride findOverride(UUID cohortId, String key) {
        return overrideRepository.findByCourseCohortIdAndParamKey(cohortId, key).orElse(null);
    }

    private ResolvedCourseParameter resolve(BackofficeParameterResponse parameter,
            CourseCohortParameterOverride override) {
        if (override == null) {
            return new ResolvedCourseParameter(parameter.getKey(), parameter.getValue(),
                    parameter.getVersion(), false, null, null, null);
        }
        try {
            return new ResolvedCourseParameter(parameter.getKey(), CourseParameterJson.read(override.getValue()),
                    parameter.getVersion(), true, override.getBasedOnGlobalVersion(), override.getUpdatedBy(),
                    override.getUpdatedAt());
        } catch (IllegalArgumentException exception) {
            return new ResolvedCourseParameter(parameter.getKey(), parameter.getValue(),
                    parameter.getVersion(), false, null, null, null);
        }
    }

    private ResponseStatusException unavailable(String key) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Course parameter is not available: " + key);
    }
}
