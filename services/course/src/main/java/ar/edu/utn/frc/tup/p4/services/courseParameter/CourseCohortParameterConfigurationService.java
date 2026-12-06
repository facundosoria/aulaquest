package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterClient;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterConfigurationResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterEffectiveValueDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterValueDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterValidationResponse;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortParameterOverride;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortParameterOverrideRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortMembershipResolver;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseParametersChanged;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Owns cohort COURSE-parameter overrides and their effective read model. */
@Service
@SuppressWarnings({"PMD.CommentRequired", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.GodClass",
        "PMD.AvoidDuplicateLiterals"})
public class CourseCohortParameterConfigurationService {

    public static final String DEFAULT_MODE = "DEFAULT";
    public static final String OVERRIDDEN_MODE = "OVERRIDDEN";

    private final CourseCohortRepository cohortRepository;
    private final CourseCohortParameterOverrideRepository overrideRepository;
    private final CohortMembershipResolver membershipResolver;
    private final CurrentUserProvider currentUserProvider;
    private final BackofficeParameterCache defaults;
    private final BackofficeParameterClient backofficeClient;
    private final ApplicationEventPublisher applicationEvents;

    @Autowired
    public CourseCohortParameterConfigurationService(
            CourseCohortRepository cohortRepository,
            CourseCohortParameterOverrideRepository overrideRepository,
            CohortMembershipResolver membershipResolver,
            CurrentUserProvider currentUserProvider,
            BackofficeParameterCache defaults,
            BackofficeParameterClient backofficeClient,
            ApplicationEventPublisher eventPublisher) {
        this.cohortRepository = cohortRepository;
        this.overrideRepository = overrideRepository;
        this.membershipResolver = membershipResolver;
        this.currentUserProvider = currentUserProvider;
        this.defaults = defaults;
        this.backofficeClient = backofficeClient;
        this.applicationEvents = eventPublisher;
    }

    /** Compatibility constructor for callers that do not observe change events. */
    public CourseCohortParameterConfigurationService(
            CourseCohortRepository cohortRepository,
            CourseCohortParameterOverrideRepository overrideRepository,
            CohortMembershipResolver membershipResolver,
            CurrentUserProvider currentUserProvider,
            BackofficeParameterCache defaults,
            BackofficeParameterClient backofficeClient) {
        this(cohortRepository, overrideRepository, membershipResolver, currentUserProvider, defaults,
                backofficeClient, event -> { });
    }

    /** Reads effective values, resolving every missing override from the cache. */
    @Transactional(readOnly = true)
    public CourseParameterConfigurationResponseDto get(UUID cohortId) {
        CohortMembership membership = membershipResolver.getMembership(cohortId);
        if (!membership.isCanRead()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
        }
        CourseCohort cohort = findActive(cohortId);
        Map<String, CourseCohortParameterOverride> overrides = overrideRepository
                .findAllByCourseCohortId(cohortId).stream()
                .collect(Collectors.toMap(CourseCohortParameterOverride::getParamKey, Function.identity()));
        CourseParameterConfigurationResponseDto response = response(cohort, overrides);
        if (membership.getRole() == CohortMembershipRole.STUDENT && response.getParameters() != null) {
            // A student reads the values its screens need, not which teacher changed them.
            response.getParameters().values().forEach(value -> value.updatedBy(null));
        }
        return response;
    }

    /** Reads the complete effective snapshot for an authenticated service principal. */
    @Transactional(readOnly = true)
    public CourseParameterConfigurationResponseDto getForService(UUID cohortId) {
        CourseCohort cohort = findActive(cohortId);
        Map<String, CourseCohortParameterOverride> overrides = overrideRepository
                .findAllByCourseCohortId(cohortId).stream()
                .collect(Collectors.toMap(CourseCohortParameterOverride::getParamKey, Function.identity()));
        return response(cohort, overrides);
    }

    /** Reads one effective parameter for an authenticated service principal. */
    @Transactional(readOnly = true)
    public CourseParameterEffectiveValueDto getForService(UUID cohortId, String key) {
        CourseCohort cohort = findActive(cohortId);
        BackofficeParameterResponse global = requireDefault(key, cohort.getOrganizationId());
        CourseCohortParameterOverride override = overrideRepository
                .findByCourseCohortIdAndParamKey(cohortId, global.getKey()).orElse(null);
        CourseParameterValueDto value = value(global, override);
        return new CourseParameterEffectiveValueDto()
                .courseCohortId(cohortId)
                .key(global.getKey())
                .configurationRevision(cohort.getCourseParametersRevision())
                .value(value.getValue() != null && value.getValue().isPresent() ? value.getValue().get() : null)
                .globalVersion(value.getGlobalVersion())
                .mode(value.getMode() != null ? CourseParameterEffectiveValueDto.ModeEnum.fromValue(value.getMode().getValue()) : null)
                .overridden(value.getOverridden())
                .basedOnGlobalVersion(value.getBasedOnGlobalVersion() != null && value.getBasedOnGlobalVersion().isPresent()
                        ? value.getBasedOnGlobalVersion().get() : null)
                .updatedBy(value.getUpdatedBy() != null && value.getUpdatedBy().isPresent()
                        ? value.getUpdatedBy().get() : null)
                .updatedAt(value.getUpdatedAt() != null && value.getUpdatedAt().isPresent()
                        ? value.getUpdatedAt().get() : null)
                .name(value.getName() != null && value.getName().isPresent() ? value.getName().get() : null)
                .description(value.getDescription() != null && value.getDescription().isPresent()
                        ? value.getDescription().get() : null)
                .valueType(value.getValueType() != null && value.getValueType().isPresent()
                        ? value.getValueType().get() : null)
                .constraints(value.getConstraints() != null && value.getConstraints().isPresent()
                        ? value.getConstraints().get() : null);
    }

    /** Validates and stores one or more overrides with optimistic concurrency. */
    @Transactional
    public CourseParameterConfigurationResponseDto update(UUID cohortId,
            CourseParameterConfigurationRequestDto request, String ifMatch) {
        assertCanWrite(cohortId);
        CourseCohort cohort = lockedActive(cohortId);
        assertEditable(cohort);
        assertRevision(cohort, ifMatch);
        if (request == null || request.getParameters() == null || request.getParameters().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "parameters must contain at least one value");
        }
        UUID organizationId = requireOrganization(cohort);

        UUID actor = currentUserProvider.getUserId();
        LocalDateTime now = LocalDateTime.now();
        for (Map.Entry<String, Object> candidate : request.getParameters().entrySet()) {
            String key = candidate.getKey();
            BackofficeParameterResponse global = requireDefault(key, organizationId);
            BackofficeParameterValidationResponse validation = backofficeClient.validate(
                    key, candidate.getValue(), organizationId);
            if (validation == null || !validation.isValid()) {
                throw invalidOverride(key, validation);
            }
            CourseCohortParameterOverride override = overrideRepository
                    .findByCourseCohortIdAndParamKey(cohortId, key)
                    .orElseGet(CourseCohortParameterOverride::new);
            override.setCourseCohortId(cohortId);
            override.setParamKey(key);
            override.setValue(CourseParameterJson.write(candidate.getValue()));
            override.setBasedOnGlobalVersion(Objects.requireNonNullElse(
                    validation.getGlobalVersion(), global.getVersion()));
            override.setUpdatedBy(actor);
            override.setUpdatedAt(now);
            overrideRepository.save(override);
        }
        cohort.setCourseParametersRevision(cohort.getCourseParametersRevision() + 1);
        cohort.setLastUpdatedUser(actor);
        cohort.setLastUpdatedDatetime(now);
        cohortRepository.saveAndFlush(cohort);
        applicationEvents.publishEvent(new CourseParametersChanged(cohortId,
                cohort.getCourseParametersRevision(), List.copyOf(request.getParameters().keySet()),
                now.atZone(ZoneId.systemDefault()).toInstant()));
        return getAfterWrite(cohort);
    }

    /** Restores one parameter to the current global default. */
    @Transactional
    public CourseParameterConfigurationResponseDto restore(UUID cohortId, String key, String ifMatch) {
        assertCanWrite(cohortId);
        CourseCohort cohort = lockedActive(cohortId);
        assertEditable(cohort);
        assertRevision(cohort, ifMatch);
        requireDefault(key, cohort.getOrganizationId());
        overrideRepository.findByCourseCohortIdAndParamKey(cohortId, key)
                .ifPresent(overrideRepository::delete);
        LocalDateTime now = LocalDateTime.now();
        cohort.setCourseParametersRevision(cohort.getCourseParametersRevision() + 1);
        cohort.setLastUpdatedUser(currentUserProvider.getUserId());
        cohort.setLastUpdatedDatetime(now);
        cohortRepository.saveAndFlush(cohort);
        applicationEvents.publishEvent(new CourseParametersChanged(cohortId,
                cohort.getCourseParametersRevision(), List.of(key),
                now.atZone(ZoneId.systemDefault()).toInstant()));
        return getAfterWrite(cohort);
    }

    private CourseParameterConfigurationResponseDto getAfterWrite(CourseCohort cohort) {
        Map<String, CourseCohortParameterOverride> overrides = overrideRepository
                .findAllByCourseCohortId(cohort.getId()).stream()
                .collect(Collectors.toMap(CourseCohortParameterOverride::getParamKey, Function.identity()));
        return response(cohort, overrides);
    }

    private CourseParameterConfigurationResponseDto response(CourseCohort cohort,
            Map<String, CourseCohortParameterOverride> overrides) {
        Map<String, CourseParameterValueDto> parameters = new LinkedHashMap<>();
        for (BackofficeParameterResponse global : defaults.getAll(requireOrganization(cohort))) {
            String key = global.getKey();
            parameters.put(key, value(global, overrides.get(key)));
        }
        CourseParameterConfigurationResponseDto result = new CourseParameterConfigurationResponseDto();
        result.setCourseCohortId(cohort.getId());
        result.setRevision(cohort.getCourseParametersRevision());
        result.setParameters(parameters);
        return result;
    }

    private BackofficeParameterResponse requireDefault(String key, UUID organizationId) {
        java.util.Optional<BackofficeParameterResponse> defaultValue = defaults.get(
                requireOrganization(organizationId), key);
        if (defaultValue.isPresent()) {
            return defaultValue.get();
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Parameter is not enabled for cohort overrides: " + key);
    }

    private UUID requireOrganization(CourseCohort cohort) {
        return requireOrganization(cohort.getOrganizationId());
    }

    private UUID requireOrganization(UUID organizationId) {
        if (organizationId == null) {
        // Without an organization, defaults cannot be resolved; return a controlled error.
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Course cohort organization is unavailable");
        }
        return organizationId;
    }

    private CourseParameterValueDto value(BackofficeParameterResponse global,
            CourseCohortParameterOverride override) {
        if (override == null) {
            return new CourseParameterValueDto()
                    .value(global.getValue())
                    .globalVersion(global.getVersion())
                    .mode(CourseParameterValueDto.ModeEnum.DEFAULT)
                    .overridden(false)
                    .name(global.getName())
                    .description(global.getDescription())
                    .valueType(global.getValueType())
                    .constraints(global.getConstraints());
        }
        OffsetDateTime updatedAt = override.getUpdatedAt() != null
                ? override.getUpdatedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime()
                : null;
        return new CourseParameterValueDto()
                .value(CourseParameterJson.read(override.getValue()))
                .globalVersion(global.getVersion())
                .mode(CourseParameterValueDto.ModeEnum.OVERRIDDEN)
                .overridden(true)
                .basedOnGlobalVersion(override.getBasedOnGlobalVersion())
                .updatedBy(override.getUpdatedBy())
                .updatedAt(updatedAt)
                .name(global.getName())
                .description(global.getDescription())
                .valueType(global.getValueType())
                .constraints(global.getConstraints());
    }

    private ResponseStatusException invalidOverride(String key, BackofficeParameterValidationResponse validation) {
        String errors = validation == null || validation.getErrors().isEmpty()
                ? "value is invalid"
                : validation.getErrors().stream()
                        .map(error -> (error.getField() == null ? "value" : error.getField())
                                + ": " + error.getMessage())
                        .collect(Collectors.joining(", "));
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Invalid override for " + key + ": " + errors);
    }

    private void assertCanWrite(UUID cohortId) {
        if (!membershipResolver.getMembership(cohortId).isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
        }
    }

    private CourseCohort findActive(UUID cohortId) {
        return cohortRepository.findByIdAndActiveTrue(cohortId).orElseThrow(this::cohortNotFound);
    }

    private CourseCohort lockedActive(UUID cohortId) {
        return cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId).orElseThrow(this::cohortNotFound);
    }

    private CourseException cohortNotFound() {
        return new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND,
                "Course Cohort not found");
    }

    private void assertEditable(CourseCohort cohort) {
        if (cohort.getStatus() == CohortStatus.ARCHIVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An archived Course Cohort cannot be edited");
        }
    }

    private void assertRevision(CourseCohort cohort, String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED,
                    "If-Match is required; reload course parameters before editing");
        }
        if (!ifMatch.matches("\"[0-9]+\"")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "If-Match must contain one quoted decimal parameter revision");
        }
        if (!ifMatch.equals("\"" + cohort.getCourseParametersRevision() + "\"")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Course parameters were modified; reload before applying changes again");
        }
    }
}
