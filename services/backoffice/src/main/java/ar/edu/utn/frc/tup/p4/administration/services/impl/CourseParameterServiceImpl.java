package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.CourseParameterDefaultDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.mappers.GlobalParameterMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.services.CourseParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.UUID;

/**
 * Implementation of {@link CourseParameterService} (S3-05). Reuses the
 * validation strategies through {@link ParameterValidationService} instead of
 * duplicating them.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseParameterServiceImpl implements CourseParameterService {

    /** Classification of the parameters a cohort may override. */
    private static final String COURSE_TYPE = "COURSE";

    /** Active parameter status. */
    private static final String STATUS_ACTIVE = "ACTIVE";

    /** Repository of parameter definitions. */
    private final ParameterDefinitionRepository parameterDefinitionRepository;

    /** Repository of current global values. */
    private final GlobalParameterRepository globalParameterRepository;

    /** Organization-specific parameter values. */
    private final OrganizationParameterRepository organizationParameterRepository;

    /** Organization-owned COURSE definitions. */
    private final OrganizationParameterDefinitionRepository organizationParameterDefinitionRepository;

    /** Maps entities to response DTOs. */
    private final GlobalParameterMapper parameterMapper;

    /** Strategy-based value validation. */
    private final ParameterValidationService parameterValidationService;

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<CourseParameterDefaultDto> getCourseDefaults() {
        return getCourseDefaults(STATUS_ACTIVE);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<CourseParameterDefaultDto> getCourseDefaults(String status) {
        // The Courses cache refresh (a service without organization) reads globals.
        Optional<UUID> organizationId = OrganizationContext.organizationOrGlobalForService();
        List<ParameterDefinition> definitions;
        if (status == null || "ALL".equalsIgnoreCase(status.trim())) {
            definitions = parameterDefinitionRepository
                    .findByParameterTypeOrderByParamKeyAsc(COURSE_TYPE);
        } else {
            definitions = parameterDefinitionRepository
                    .findByParameterTypeAndStatusOrderByParamKeyAsc(COURSE_TYPE, status.trim().toUpperCase(Locale.ROOT));
        }
        List<String> keys = definitions.stream().map(ParameterDefinition::getParamKey).toList();
        Map<String, GlobalParameter> globalsByKey = (keys.isEmpty() ? List.<GlobalParameter>of()
                : globalParameterRepository.findByParamKeyIn(keys)).stream()
                .collect(Collectors.toMap(GlobalParameter::getParamKey, Function.identity()));
        Map<String, OrganizationParameter> overrides = organizationId
                .map(organizationParameterRepository::findAllByOrganizationId)
                .orElseGet(List::of).stream()
                .collect(Collectors.toMap(OrganizationParameter::getParamKey, Function.identity()));

        List<CourseParameterDefaultDto> results = definitions.stream()
                .filter(definition -> hasGlobalValue(definition, globalsByKey))
                .map(definition -> toCourseDefault(definition, globalsByKey.get(definition.getParamKey()),
                        overrides.get(definition.getParamKey())))
                .toList();
        if (organizationId.isEmpty()) {
            return results;
        }
        results.forEach(result -> result.setOrganizationId(organizationId.get()));
        // The organization's own definitions follow the same status filter as the
        // platform ones.
        List<CourseParameterDefaultDto> organizationDefinitions = organizationParameterDefinitionRepository
                .findAllByOrganizationIdAndParameterTypeOrderByParamKeyAsc(organizationId.get(), COURSE_TYPE).stream()
                .filter(definition -> status == null || "ALL".equalsIgnoreCase(status.trim())
                        || definition.getStatus().equalsIgnoreCase(status.trim()))
                .map(definition -> toCourseDefault(definition, organizationId.get(), overrides.get(
                        definition.getParamKey())))
                .toList();
        Map<String, CourseParameterDefaultDto> merged = results.stream().collect(Collectors.toMap(
                CourseParameterDefaultDto::getKey, Function.identity(), (first, second) -> second,
                LinkedHashMap::new));
        organizationDefinitions.forEach(dto -> merged.put(dto.getKey(), dto));
        return List.copyOf(merged.values());
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<CourseParameterDefaultDto> getEffectiveCourseDefaults() {
        OrganizationContext.requireOrganizationId();
        return getCourseDefaults();
    }

    // A COURSE definition without its global row is bad seed data: skip and log it.
    private static boolean hasGlobalValue(ParameterDefinition definition, Map<String, GlobalParameter> globalsByKey) {
        if (globalsByKey.containsKey(definition.getParamKey())) {
            return true;
        }
        log.warn("Course parameter {} has no global value; left out of course-defaults", definition.getParamKey());
        return false;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public CourseParameterDefaultDto getCourseDefault(String paramKey) {
        Optional<UUID> organizationId = OrganizationContext.organizationOrGlobalForService();
        if (organizationId.isPresent()) {
            Optional<OrganizationParameterDefinition> ownedDefinition = organizationParameterDefinitionRepository
                    .findByOrganizationIdAndParamKey(organizationId.get(), paramKey)
                    .filter(definition -> STATUS_ACTIVE.equals(definition.getStatus())
                            && COURSE_TYPE.equals(definition.getParameterType()));
            if (ownedDefinition.isPresent()) {
                OrganizationParameter override = organizationParameterRepository
                        .findByOrganizationIdAndParamKey(organizationId.get(), paramKey).orElse(null);
                return toCourseDefault(ownedDefinition.get(), organizationId.get(), override);
            }
        }
        ParameterDefinition definition = findCourseDefinition(paramKey);
        GlobalParameter global = globalParameterRepository.findByParamKey(paramKey)
                .orElseThrow(() -> new ParameterNotFoundException(paramKey));
        OrganizationParameter override = organizationId.flatMap(id -> organizationParameterRepository
                .findByOrganizationIdAndParamKey(id, paramKey)).orElse(null);
        CourseParameterDefaultDto result = toCourseDefault(definition, global, override);
        organizationId.ifPresent(result::setOrganizationId);
        return result;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public ValidationResult validateCourseOverride(String paramKey, Object value) {
        UUID organizationId = OrganizationContext.requireOrganizationIdOrServiceAssertion();
        Optional<OrganizationParameterDefinition> organizationDefinition = organizationParameterDefinitionRepository
                .findByOrganizationIdAndParamKey(organizationId, paramKey)
                .filter(definition -> STATUS_ACTIVE.equals(definition.getStatus())
                        && COURSE_TYPE.equals(definition.getParameterType()));
        if (organizationDefinition.isPresent()) {
            OrganizationParameter current = organizationParameterRepository
                    .findByOrganizationIdAndParamKey(organizationId, paramKey).orElse(null);
            ValidationResult result = parameterValidationService.validate(
                    toValidationDefinition(organizationDefinition.get()), value);
            List<ValidationError> errors = result.getErrors().stream().map(CourseParameterServiceImpl::toContractCode)
                    .toList();
            return ValidationResult.builder().valid(errors.isEmpty()).errors(errors)
                    .globalVersion(current == null ? 1 : current.getVersion()).build();
        }
        ParameterDefinition definition = findCourseDefinition(paramKey);
        GlobalParameter global = globalParameterRepository.findByParamKey(paramKey)
                .orElseThrow(() -> new ParameterNotFoundException(paramKey));
        OrganizationParameter override = organizationParameterRepository
                .findByOrganizationIdAndParamKey(organizationId, paramKey).orElse(null);

        ValidationResult result = parameterValidationService.validate(definition, value);
        List<ValidationError> errors = result.getErrors().stream()
                .map(error -> toContractCode(error))
                .toList();

        return ValidationResult.builder()
                .valid(errors.isEmpty())
                .errors(errors)
                .globalVersion(override == null ? global.getVersion() : override.getVersion())
                .build();
    }

    // T02 knows only the documented codes: a business rule is RULE_VIOLATION
    private static ValidationError toContractCode(ValidationError error) {
        if (!ValidationErrorCode.BUSINESS_RULE_VIOLATION.equals(error.getCode())) {
            return error;
        }
        return ValidationError.builder()
                .field(error.getField())
                .code(ValidationErrorCode.RULE_VIOLATION)
                .message(error.getMessage())
                .build();
    }

    private ParameterDefinition findCourseDefinition(String paramKey) {
        if (paramKey == null || paramKey.isBlank()) {
            throw new ParameterNotFoundException(paramKey);
        }
        return parameterDefinitionRepository.findById(paramKey)
                .filter(definition -> COURSE_TYPE.equals(definition.getParameterType())
                        && STATUS_ACTIVE.equals(definition.getStatus()))
                .orElseThrow(() -> new ParameterNotFoundException(paramKey));
    }

    private CourseParameterDefaultDto toCourseDefault(ParameterDefinition definition, GlobalParameter global,
                                                       OrganizationParameter override) {
        ParameterResponseDto base = parameterMapper.toDto(global);
        if (override != null) {
            base.setValue(override.getValue());
            base.setVersion(override.getVersion());
            base.setUpdatedAt(override.getUpdatedAt());
        }
        CourseParameterDefaultDto dto = new CourseParameterDefaultDto();
        dto.setKey(base.getKey());
        dto.setName(base.getName());
        dto.setDescription(base.getDescription());
        dto.setValue(base.getValue());
        dto.setVersion(base.getVersion());
        dto.setStatus(base.getStatus());
        dto.setValueType(base.getValueType());
        dto.setConsumers(base.getConsumers());
        dto.setUpdatedAt(base.getUpdatedAt());
        dto.setParameterType(definition.getParameterType());
        dto.setConstraints(definition.getValidationRules());
        dto.setLifecycleStatus(definition.getStatus());
        dto.setScope(definition.getScope() == null ? "PLATFORM" : definition.getScope());
        return dto;
    }

    private CourseParameterDefaultDto toCourseDefault(OrganizationParameterDefinition definition, UUID organizationId,
                                                       OrganizationParameter value) {
        CourseParameterDefaultDto dto = new CourseParameterDefaultDto();
        dto.setKey(definition.getParamKey());
        dto.setName(definition.getName());
        dto.setDescription(definition.getDescription());
        dto.setValue(value == null ? definition.getDefaultValue() : value.getValue());
        dto.setVersion(value == null ? 1 : value.getVersion());
        dto.setStatus("CONFIRMED");
        dto.setValueType(definition.getValueType());
        dto.setParameterType(definition.getParameterType());
        dto.setUpdatedAt(value == null ? definition.getCreatedAt() : value.getUpdatedAt());
        dto.setOrganizationId(organizationId);
        dto.setOwnerMicroservice(definition.getOwnerMicroservice());
        dto.setScope("ORGANIZATION");
        dto.setOrigin(definition.getOrigin());
        dto.setDynamic(true);
        dto.setConstraints(definition.getValidationRules());
        dto.setLifecycleStatus(definition.getStatus());
        return dto;
    }

    private ParameterDefinition toValidationDefinition(OrganizationParameterDefinition definition) {
        return ParameterDefinition.builder().paramKey(definition.getParamKey()).name(definition.getName())
                .description(definition.getDescription()).ownerMicroservice(definition.getOwnerMicroservice())
                .parameterType(definition.getParameterType()).valueType(definition.getValueType())
                .validationRules(definition.getValidationRules()).defaultValue(definition.getDefaultValue())
                .scope("ORGANIZATION").status(definition.getStatus()).origin(definition.getOrigin())
                .createdAt(definition.getCreatedAt()).createdBy(definition.getCreatedBy()).build();
    }
}
