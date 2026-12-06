package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.CourseParameterDefaultDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.mappers.GlobalParameterMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("CourseParameterServiceImpl Tests")
class CourseParameterServiceImplTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");

    private static final String KEY = "PAR-12";
    private static final String SYSTEM_KEY = "PAR-06";

    @Mock
    private ParameterDefinitionRepository parameterDefinitionRepository;

    @Mock
    private GlobalParameterRepository globalParameterRepository;

    @Mock
    private OrganizationParameterRepository organizationParameterRepository;

    @Mock
    private OrganizationParameterDefinitionRepository organizationParameterDefinitionRepository;

    @Mock
    private GlobalParameterMapper parameterMapper;

    @Mock
    private ParameterValidationService parameterValidationService;

    @InjectMocks
    private CourseParameterServiceImpl service;

    @BeforeEach
    void setOrganizationContext() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clearOrganizationContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    private ParameterDefinition definition(String key, String type) {
        return ParameterDefinition.builder()
                .paramKey(key)
                .parameterType(type)
                .status("ACTIVE")
                .valueType("INTEGER")
                .validationRules(Map.of("min", 1, "max", 10))
                .build();
    }

    private GlobalParameter global(String key, int version) {
        return GlobalParameter.builder().paramKey(key).version(version).build();
    }

    @Test
    @DisplayName("getCourseDefaults returns active COURSE parameters ordered by key with type and constraints")
    void getCourseDefaults_courseDefinitions_returnsMappedWithConstraints() {
        // GIVEN
        ParameterDefinition def1 = definition("PAR-01", "COURSE");
        ParameterDefinition def2 = definition("PAR-12", "COURSE");
        GlobalParameter global1 = global("PAR-01", 2);
        GlobalParameter global2 = global("PAR-12", 4);
        when(parameterDefinitionRepository.findByParameterTypeAndStatusOrderByParamKeyAsc("COURSE", "ACTIVE"))
                .thenReturn(List.of(def1, def2));
        when(globalParameterRepository.findByParamKeyIn(List.of("PAR-01", "PAR-12"))).thenReturn(List.of(global1, global2));
        when(parameterMapper.toDto(global1)).thenReturn(ParameterResponseDto.builder().key("PAR-01").version(2).build());
        when(parameterMapper.toDto(global2)).thenReturn(ParameterResponseDto.builder().key("PAR-12").version(4).build());

        // WHEN
        List<CourseParameterDefaultDto> result = service.getCourseDefaults();

        // THEN
        assertEquals(2, result.size());
        assertEquals("PAR-01", result.get(0).getKey());
        assertEquals("PAR-12", result.get(1).getKey());
        assertEquals("COURSE", result.get(0).getParameterType());
        assertEquals(Map.of("min", 1, "max", 10), result.get(0).getConstraints());
        assertEquals(ORGANIZATION_ID, result.get(0).getOrganizationId());
        verify(parameterDefinitionRepository).findByParameterTypeAndStatusOrderByParamKeyAsc("COURSE", "ACTIVE");
    }

    @Test
    @DisplayName("getCourseDefaults skips definitions without a global value")
    void getCourseDefaults_definitionWithoutGlobal_isSkipped() {
        // GIVEN
        when(parameterDefinitionRepository.findByParameterTypeAndStatusOrderByParamKeyAsc("COURSE", "ACTIVE"))
                .thenReturn(List.of(definition(KEY, "COURSE")));
        when(globalParameterRepository.findByParamKeyIn(List.of(KEY))).thenReturn(List.of());

        // WHEN
        List<CourseParameterDefaultDto> result = service.getCourseDefaults();

        // THEN
        assertTrue(result.isEmpty());
        verifyNoInteractions(parameterMapper);
    }

    @Test
    @DisplayName("getCourseDefaults returns empty list and early returns when there are no active definitions")
    void getCourseDefaults_noDefinitions_returnsEmptyAndDoesNotQueryGlobals() {
        // GIVEN
        when(parameterDefinitionRepository.findByParameterTypeAndStatusOrderByParamKeyAsc("COURSE", "ACTIVE"))
                .thenReturn(List.of());

        // WHEN
        List<CourseParameterDefaultDto> result = service.getCourseDefaults();

        // THEN
        assertTrue(result.isEmpty());
        verify(globalParameterRepository, never()).findByParamKeyIn(any());
    }

    @Test
    @DisplayName("getCourseDefaults with ALL or null queries all definitions regardless of status")
    void getCourseDefaults_withAllOrNullStatus_queriesAllDefinitions() {
        // GIVEN
        ParameterDefinition def1 = definition("PAR-01", "COURSE");
        GlobalParameter global1 = global("PAR-01", 2);
        when(parameterDefinitionRepository.findByParameterTypeOrderByParamKeyAsc("COURSE"))
                .thenReturn(List.of(def1));
        when(globalParameterRepository.findByParamKeyIn(List.of("PAR-01"))).thenReturn(List.of(global1));
        when(parameterMapper.toDto(global1)).thenReturn(ParameterResponseDto.builder().key("PAR-01").version(2).build());

        // WHEN
        List<CourseParameterDefaultDto> resultAll = service.getCourseDefaults("ALL");
        List<CourseParameterDefaultDto> resultNull = service.getCourseDefaults((String) null);

        // THEN
        assertEquals(1, resultAll.size());
        assertEquals(1, resultNull.size());
        verify(parameterDefinitionRepository, times(2))
                .findByParameterTypeOrderByParamKeyAsc("COURSE");
    }

    @Test
    @DisplayName("getCourseDefaults with DEPRECATED queries deprecated definitions")
    void getCourseDefaults_withDeprecatedStatus_queriesDeprecatedDefinitions() {
        // GIVEN
        ParameterDefinition def1 = definition("PAR-99", "COURSE");
        def1.setStatus("DEPRECATED");
        GlobalParameter global1 = global("PAR-99", 5);
        when(parameterDefinitionRepository.findByParameterTypeAndStatusOrderByParamKeyAsc("COURSE", "DEPRECATED"))
                .thenReturn(List.of(def1));
        when(globalParameterRepository.findByParamKeyIn(List.of("PAR-99"))).thenReturn(List.of(global1));
        when(parameterMapper.toDto(global1)).thenReturn(ParameterResponseDto.builder().key("PAR-99").version(5).status("CONFIRMED").build());

        // WHEN
        List<CourseParameterDefaultDto> result = service.getCourseDefaults("DEPRECATED");

        // THEN
        assertEquals(1, result.size());
        assertEquals("PAR-99", result.get(0).getKey());
        assertEquals("CONFIRMED", result.get(0).getStatus());
        assertEquals("DEPRECATED", result.get(0).getLifecycleStatus());
        verify(parameterDefinitionRepository).findByParameterTypeAndStatusOrderByParamKeyAsc("COURSE", "DEPRECATED");
    }

    @Test
    @DisplayName("getCourseDefaults applies the status filter to the organization's own definitions too")
    void getCourseDefaults_organizationDefinitions_followTheStatusFilter() {
        // GIVEN the organization owns one active and one deprecated COURSE definition
        OrganizationParameterDefinition active = organizationDefinition("org.active", "ACTIVE");
        OrganizationParameterDefinition deprecated = organizationDefinition("org.retired", "DEPRECATED");
        when(organizationParameterDefinitionRepository.findAllByOrganizationIdAndParameterTypeOrderByParamKeyAsc(
                ORGANIZATION_ID, "COURSE")).thenReturn(List.of(active, deprecated));

        // WHEN
        List<CourseParameterDefaultDto> deprecatedOnly = service.getCourseDefaults("DEPRECATED");
        List<CourseParameterDefaultDto> activeOnly = service.getCourseDefaults("ACTIVE");
        List<CourseParameterDefaultDto> all = service.getCourseDefaults("ALL");

        // THEN
        assertEquals(List.of("org.retired"), deprecatedOnly.stream().map(CourseParameterDefaultDto::getKey).toList());
        assertEquals("DEPRECATED", deprecatedOnly.get(0).getLifecycleStatus());
        assertEquals(List.of("org.active"), activeOnly.stream().map(CourseParameterDefaultDto::getKey).toList());
        assertEquals(List.of("org.active", "org.retired"),
                all.stream().map(CourseParameterDefaultDto::getKey).toList());
    }

    private OrganizationParameterDefinition organizationDefinition(String key, String status) {
        OrganizationParameterDefinition definition = new OrganizationParameterDefinition();
        definition.setOrganizationId(ORGANIZATION_ID);
        definition.setParamKey(key);
        definition.setName(key);
        definition.setParameterType("COURSE");
        definition.setValueType("STRING");
        definition.setDefaultValue("value");
        definition.setStatus(status);
        definition.setOrigin("MANUAL");
        return definition;
    }

    @Test
    @DisplayName("getCourseDefaults gives a service without organization the global defaults")
    void getCourseDefaults_serviceWithoutOrganization_returnsGlobalDefaults() {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "service");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        GlobalParameter global = global(KEY, 4);
        when(parameterDefinitionRepository.findByParameterTypeAndStatusOrderByParamKeyAsc("COURSE", "ACTIVE"))
                .thenReturn(List.of(definition(KEY, "COURSE")));
        when(globalParameterRepository.findByParamKeyIn(List.of(KEY))).thenReturn(List.of(global));
        when(parameterMapper.toDto(global)).thenReturn(ParameterResponseDto.builder().key(KEY).version(4).build());

        // WHEN
        List<CourseParameterDefaultDto> result = service.getCourseDefaults();

        // THEN
        assertEquals(1, result.size());
        assertEquals(4, result.get(0).getVersion());
        verify(organizationParameterRepository, never()).findAllByOrganizationId(any());
    }

    @Test
    @DisplayName("getCourseDefaults exposes only platform defaults without organization context")
    void getCourseDefaults_withoutOrganization_returnsPlatformDefaults() {
        // GIVEN
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        GlobalParameter global = global(KEY, 4);
        when(parameterDefinitionRepository.findByParameterTypeAndStatusOrderByParamKeyAsc("COURSE", "ACTIVE"))
                .thenReturn(List.of(definition(KEY, "COURSE")));
        when(globalParameterRepository.findByParamKeyIn(List.of(KEY))).thenReturn(List.of(global));
        when(parameterMapper.toDto(global)).thenReturn(ParameterResponseDto.builder().key(KEY).version(4).build());

        // WHEN
        List<CourseParameterDefaultDto> result = service.getCourseDefaults();

        // THEN
        assertEquals(1, result.size());
        assertEquals(4, result.get(0).getVersion());
        verify(organizationParameterRepository, never()).findAllByOrganizationId(any());
    }

    @Test
    @DisplayName("getCourseDefault returns the COURSE parameter with type and constraints")
    void getCourseDefault_courseKey_returnsMapped() {
        // GIVEN
        GlobalParameter global = global(KEY, 4);
        when(parameterDefinitionRepository.findById(KEY)).thenReturn(Optional.of(definition(KEY, "COURSE")));
        when(globalParameterRepository.findByParamKey(KEY)).thenReturn(Optional.of(global));
        when(parameterMapper.toDto(global)).thenReturn(ParameterResponseDto.builder().key(KEY).version(4).build());

        // WHEN
        CourseParameterDefaultDto result = service.getCourseDefault(KEY);

        // THEN
        assertEquals(KEY, result.getKey());
        assertEquals("COURSE", result.getParameterType());
        assertEquals(Map.of("min", 1, "max", 10), result.getConstraints());
        assertEquals(ORGANIZATION_ID, result.getOrganizationId());
    }

    @Test
    @DisplayName("getCourseDefault returns the active organization's value override")
    void getCourseDefault_organizationOverride_returnsScopedValue() {
        // GIVEN
        GlobalParameter global = global(KEY, 4);
        OrganizationParameter override = OrganizationParameter.builder()
                .organizationId(ORGANIZATION_ID)
                .paramKey(KEY)
                .value(Map.of("initial_lives", 2, "max_lives", 4))
                .version(5)
                .build();
        when(parameterDefinitionRepository.findById(KEY)).thenReturn(Optional.of(definition(KEY, "COURSE")));
        when(globalParameterRepository.findByParamKey(KEY)).thenReturn(Optional.of(global));
        when(organizationParameterRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, KEY))
                .thenReturn(Optional.of(override));
        when(parameterMapper.toDto(global)).thenReturn(ParameterResponseDto.builder().key(KEY).version(4).build());

        // WHEN
        CourseParameterDefaultDto result = service.getCourseDefault(KEY);

        // THEN
        assertEquals(override.getValue(), result.getValue());
        assertEquals(5, result.getVersion());
        verify(organizationParameterRepository).findByOrganizationIdAndParamKey(ORGANIZATION_ID, KEY);
    }

    @Test
    @DisplayName("getCourseDefault throws not found for a SYSTEM parameter")
    void getCourseDefault_systemKey_throwsNotFound() {
        // GIVEN
        when(parameterDefinitionRepository.findById(SYSTEM_KEY))
                .thenReturn(Optional.of(definition(SYSTEM_KEY, "SYSTEM")));

        // WHEN
        Executable call = () -> service.getCourseDefault(SYSTEM_KEY);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        assertTrue(exception.getMessage().contains(SYSTEM_KEY));
        verifyNoInteractions(globalParameterRepository);
    }

    @Test
    @DisplayName("getCourseDefault throws not found for an unknown key")
    void getCourseDefault_unknownKey_throwsNotFound() {
        // GIVEN
        when(parameterDefinitionRepository.findById("NOPE")).thenReturn(Optional.empty());

        // WHEN
        Executable call = () -> service.getCourseDefault("NOPE");

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        assertTrue(exception.getMessage().contains("NOPE"));
    }

    @Test
    @DisplayName("getCourseDefault throws not found when the global value is missing")
    void getCourseDefault_missingGlobal_throwsNotFound() {
        // GIVEN
        when(parameterDefinitionRepository.findById(KEY)).thenReturn(Optional.of(definition(KEY, "COURSE")));
        when(globalParameterRepository.findByParamKey(KEY)).thenReturn(Optional.empty());

        // WHEN
        Executable call = () -> service.getCourseDefault(KEY);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        assertTrue(exception.getMessage().contains(KEY));
    }

    @Test
    @DisplayName("getCourseDefault throws not found when key is null")
    void getCourseDefault_nullKey_throwsNotFound() {
        // GIVEN
        String nullKey = null;

        // WHEN
        Executable call = () -> service.getCourseDefault(nullKey);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        verifyNoInteractions(parameterDefinitionRepository);
        verifyNoInteractions(globalParameterRepository);
    }

    @Test
    @DisplayName("getCourseDefault throws not found when key is blank")
    void getCourseDefault_blankKey_throwsNotFound() {
        // GIVEN
        String blankKey = "   ";

        // WHEN
        Executable call = () -> service.getCourseDefault(blankKey);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        verifyNoInteractions(parameterDefinitionRepository);
        verifyNoInteractions(globalParameterRepository);
    }

    @Test
    @DisplayName("validateCourseOverride returns valid result with the global version")
    void validateCourseOverride_validValue_returnsValidWithVersion() {
        // GIVEN
        ParameterDefinition def = definition("PAR-13", "COURSE");
        when(parameterDefinitionRepository.findById("PAR-13")).thenReturn(Optional.of(def));
        when(parameterValidationService.validate(def, 5)).thenReturn(ValidationResult.valid());
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(global("PAR-13", 4)));

        // WHEN
        ValidationResult result = service.validateCourseOverride("PAR-13", 5);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
        assertEquals(4, result.getGlobalVersion());
    }

    @Test
    @DisplayName("validateCourseOverride reads organization scope from the trusted header")
    void validateCourseOverride_serviceWithHeader_usesOrganizationOverrideVersion() {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "service");
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        ParameterDefinition def = definition(KEY, "COURSE");
        OrganizationParameter override = OrganizationParameter.builder()
                .organizationId(ORGANIZATION_ID).paramKey(KEY).version(7).build();
        when(parameterDefinitionRepository.findById(KEY)).thenReturn(Optional.of(def));
        when(globalParameterRepository.findByParamKey(KEY)).thenReturn(Optional.of(global(KEY, 4)));
        when(organizationParameterRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, KEY))
                .thenReturn(Optional.of(override));
        when(parameterValidationService.validate(def, 5)).thenReturn(ValidationResult.valid());

        // WHEN
        ValidationResult result = service.validateCourseOverride(KEY, 5);

        // THEN
        assertTrue(result.isValid());
        assertEquals(7, result.getGlobalVersion());
        verify(organizationParameterRepository).findByOrganizationIdAndParamKey(ORGANIZATION_ID, KEY);
    }

    @Test
    @DisplayName("validateCourseOverride accepts an organization-owned COURSE key for cohort validation")
    void validateCourseOverride_organizationCourseKey_usesOrganizationDefinition() {
        // GIVEN
        OrganizationParameterDefinition definition = new OrganizationParameterDefinition();
        definition.setOrganizationId(ORGANIZATION_ID);
        definition.setParamKey("org.course.limit");
        definition.setName("Course limit");
        definition.setOwnerMicroservice("T12_BACKOFFICE");
        definition.setParameterType("COURSE");
        definition.setValueType("INTEGER");
        definition.setValidationRules(Map.of("min", 1, "max", 10));
        definition.setDefaultValue(5);
        definition.setStatus("ACTIVE");
        definition.setOrigin("MANUAL");
        OrganizationParameter current = OrganizationParameter.builder().organizationId(ORGANIZATION_ID)
                .paramKey("org.course.limit").value(5).version(3).build();
        when(organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(
                ORGANIZATION_ID, "org.course.limit")).thenReturn(Optional.of(definition));
        when(organizationParameterRepository.findByOrganizationIdAndParamKey(
                ORGANIZATION_ID, "org.course.limit")).thenReturn(Optional.of(current));
        when(parameterValidationService.validate(any(ParameterDefinition.class), eq(7)))
                .thenReturn(ValidationResult.valid());

        // WHEN
        ValidationResult result = service.validateCourseOverride("org.course.limit", 7);

        // THEN
        assertTrue(result.isValid());
        assertEquals(3, result.getGlobalVersion());
        verify(parameterDefinitionRepository, never()).findById("org.course.limit");
        verifyNoInteractions(globalParameterRepository);
    }

    @Test
    @DisplayName("validateCourseOverride rejects a service that does not assert an organization")
    void validateCourseOverride_serviceWithoutOrganization_throwsNotFound() {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "service");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        // WHEN
        Executable call = () -> service.validateCourseOverride(KEY, 5);

        // THEN
        assertThrows(ResponseStatusException.class, call);
        verifyNoInteractions(parameterValidationService);
        verifyNoInteractions(globalParameterRepository);
    }

    @Test
    @DisplayName("validateCourseOverride returns the errors and the version for an invalid value")
    void validateCourseOverride_invalidValue_returnsErrorsWithVersion() {
        // GIVEN
        ParameterDefinition def = definition(KEY, "COURSE");
        ValidationError error = ValidationError.builder()
                .field("value").code("OUT_OF_RANGE").message("must be between 1 and 10").build();
        when(parameterDefinitionRepository.findById(KEY)).thenReturn(Optional.of(def));
        when(parameterValidationService.validate(def, -5)).thenReturn(ValidationResult.invalid(error));
        when(globalParameterRepository.findByParamKey(KEY)).thenReturn(Optional.of(global(KEY, 4)));

        // WHEN
        ValidationResult result = service.validateCourseOverride(KEY, -5);

        // THEN
        assertFalse(result.isValid());
        assertEquals(List.of(error), result.getErrors());
        assertEquals(4, result.getGlobalVersion());
    }

    @Test
    @DisplayName("validateCourseOverride throws not found when the global value is missing")
    void validateCourseOverride_missingGlobal_throwsNotFound() {
        // GIVEN
        ParameterDefinition def = definition(KEY, "COURSE");
        when(parameterDefinitionRepository.findById(KEY)).thenReturn(Optional.of(def));
        when(globalParameterRepository.findByParamKey(KEY)).thenReturn(Optional.empty());

        // WHEN
        Executable call = () -> service.validateCourseOverride(KEY, 5);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        assertTrue(exception.getMessage().contains(KEY));
    }

    @Test
    @DisplayName("getCourseDefault throws not found for a DEPRECATED parameter")
    void getCourseDefault_deprecatedParameter_throwsNotFound() {
        // GIVEN
        ParameterDefinition def = ParameterDefinition.builder()
                .paramKey(KEY)
                .parameterType("COURSE")
                .status("DEPRECATED")
                .build();
        when(parameterDefinitionRepository.findById(KEY)).thenReturn(Optional.of(def));

        // WHEN
        Executable call = () -> service.getCourseDefault(KEY);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        assertTrue(exception.getMessage().contains(KEY));
    }

    @Test
    @DisplayName("validateCourseOverride throws not found for a DEPRECATED parameter")
    void validateCourseOverride_deprecatedParameter_throwsNotFound() {
        // GIVEN
        ParameterDefinition def = ParameterDefinition.builder()
                .paramKey(KEY)
                .parameterType("COURSE")
                .status("DEPRECATED")
                .build();
        when(parameterDefinitionRepository.findById(KEY)).thenReturn(Optional.of(def));

        // WHEN
        Executable call = () -> service.validateCourseOverride(KEY, 5);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        assertTrue(exception.getMessage().contains(KEY));
    }

    @Test
    @DisplayName("validateCourseOverride returns invalid when domain invariants fail")
    void validateCourseOverride_invalidDomainInvariants_returnsInvalid() {
        // GIVEN
        String par01 = "PAR-01";
        ParameterDefinition def = ParameterDefinition.builder()
                .paramKey(par01)
                .parameterType("COURSE")
                .status("ACTIVE")
                .valueType("OBJECT")
                .validationRules(Map.of("type", "object"))
                .build();
        Map<String, Object> invertedDifficulties = Map.of("easy", 500, "medium", 250, "hard", 100);
        when(parameterDefinitionRepository.findById(par01)).thenReturn(Optional.of(def));
        when(globalParameterRepository.findByParamKey(par01)).thenReturn(Optional.of(global(par01, 1)));
        ValidationError businessRule = ValidationError.builder()
                .field("value").code("BUSINESS_RULE_VIOLATION")
                .message("XP values for PAR-01 must increase from easy to medium").build();
        when(parameterValidationService.validate(def, invertedDifficulties))
                .thenReturn(ValidationResult.invalid(businessRule));

        // WHEN
        ValidationResult result = service.validateCourseOverride(par01, invertedDifficulties);

        // THEN: Courses only knows the documented RULE_VIOLATION code, with the plain message
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals("value", result.getErrors().get(0).getField());
        assertEquals("RULE_VIOLATION", result.getErrors().get(0).getCode());
        assertEquals("XP values for PAR-01 must increase from easy to medium",
                result.getErrors().get(0).getMessage());
        assertEquals(1, result.getGlobalVersion());
    }

    @Test
    @DisplayName("validateCourseOverride does not check a valid result against the legacy rules")
    void validateCourseOverride_validResult_isNotCheckedAgainstTheLegacyRules() {
        // GIVEN: the validation service accepts a value that the old PUT rules rejected
        String par01 = "PAR-01";
        ParameterDefinition def = ParameterDefinition.builder()
                .paramKey(par01)
                .parameterType("COURSE")
                .status("ACTIVE")
                .valueType("OBJECT")
                .validationRules(Map.of("type", "object"))
                .build();
        Map<String, Object> invertedDifficulties = Map.of("easy", 500, "medium", 250, "hard", 100);
        when(parameterDefinitionRepository.findById(par01)).thenReturn(Optional.of(def));
        when(globalParameterRepository.findByParamKey(par01)).thenReturn(Optional.of(global(par01, 1)));
        when(parameterValidationService.validate(def, invertedDifficulties)).thenReturn(ValidationResult.valid());

        // WHEN
        ValidationResult result = service.validateCourseOverride(par01, invertedDifficulties);

        // THEN: the result of the validation service is the answer
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
        assertEquals(1, result.getGlobalVersion());
    }

    @Test
    @DisplayName("validateCourseOverride translates only the business rule errors to RULE_VIOLATION")
    void validateCourseOverride_mixedErrors_translatesOnlyTheBusinessRuleOnes() {
        // GIVEN
        ParameterDefinition def = definition(KEY, "COURSE");
        ValidationError range = ValidationError.builder()
                .field("value").code("OUT_OF_RANGE").message("must be between 1 and 10").build();
        ValidationError businessRule = ValidationError.builder()
                .field("value").code("BUSINESS_RULE_VIOLATION").message("XP values must increase").build();
        when(parameterDefinitionRepository.findById(KEY)).thenReturn(Optional.of(def));
        when(globalParameterRepository.findByParamKey(KEY)).thenReturn(Optional.of(global(KEY, 2)));
        when(parameterValidationService.validate(def, 7))
                .thenReturn(ValidationResult.invalid(List.of(range, businessRule)));

        // WHEN
        ValidationResult result = service.validateCourseOverride(KEY, 7);

        // THEN: the order is kept and the other codes go through untouched
        assertEquals(2, result.getErrors().size());
        assertEquals("OUT_OF_RANGE", result.getErrors().get(0).getCode());
        assertEquals("must be between 1 and 10", result.getErrors().get(0).getMessage());
        assertEquals("RULE_VIOLATION", result.getErrors().get(1).getCode());
        assertEquals("XP values must increase", result.getErrors().get(1).getMessage());
        assertEquals(2, result.getGlobalVersion());
    }

    @Test
    @DisplayName("validateCourseOverride reports a lives rule failure as a rule violation")
    void validateCourseOverride_initialLivesAboveMax_returnsRuleViolation() {
        // GIVEN
        ParameterDefinition def = ParameterDefinition.builder()
                .paramKey(KEY)
                .parameterType("COURSE")
                .status("ACTIVE")
                .valueType("OBJECT")
                .validationRules(Map.of("type", "object", "rule", "lives"))
                .build();
        Map<String, Object> livesAboveMax = Map.of("initial_lives", 5, "max_lives", 3);
        when(parameterDefinitionRepository.findById(KEY)).thenReturn(Optional.of(def));
        when(globalParameterRepository.findByParamKey(KEY)).thenReturn(Optional.of(global(KEY, 4)));
        ValidationError livesRule = ValidationError.builder()
                .field("value").code("RULE_VIOLATION")
                .message("Lives rule: initial_lives <= max_lives is required").build();
        when(parameterValidationService.validate(def, livesAboveMax))
                .thenReturn(ValidationResult.invalid(livesRule));

        // WHEN
        ValidationResult result = service.validateCourseOverride(KEY, livesAboveMax);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals("value", result.getErrors().get(0).getField());
        assertEquals("RULE_VIOLATION", result.getErrors().get(0).getCode());
        assertTrue(result.getErrors().get(0).getMessage().contains("initial_lives <= max_lives"));
        assertEquals(4, result.getGlobalVersion());
    }

    @Test
    @DisplayName("validateCourseOverride throws not found for a SYSTEM parameter without validating")
    void validateCourseOverride_systemKey_throwsNotFound() {
        // GIVEN
        when(parameterDefinitionRepository.findById(SYSTEM_KEY))
                .thenReturn(Optional.of(definition(SYSTEM_KEY, "SYSTEM")));

        // WHEN
        Executable call = () -> service.validateCourseOverride(SYSTEM_KEY, 5);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        assertTrue(exception.getMessage().contains(SYSTEM_KEY));
        verify(parameterValidationService, never()).validate(any(ParameterDefinition.class), any());
    }

    @Test
    @DisplayName("validateCourseOverride throws not found for an unknown key")
    void validateCourseOverride_unknownKey_throwsNotFound() {
        // GIVEN
        when(parameterDefinitionRepository.findById("NOPE")).thenReturn(Optional.empty());

        // WHEN
        Executable call = () -> service.validateCourseOverride("NOPE", 5);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        assertTrue(exception.getMessage().contains("NOPE"));
    }

    @Test
    @DisplayName("validateCourseOverride throws not found when key is null")
    void validateCourseOverride_nullKey_throwsNotFound() {
        // GIVEN
        String nullKey = null;

        // WHEN
        Executable call = () -> service.validateCourseOverride(nullKey, 5);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        verifyNoInteractions(parameterDefinitionRepository);
        verifyNoInteractions(globalParameterRepository);
    }

    @Test
    @DisplayName("validateCourseOverride throws not found when key is blank")
    void validateCourseOverride_blankKey_throwsNotFound() {
        // GIVEN
        String blankKey = "   ";

        // WHEN
        Executable call = () -> service.validateCourseOverride(blankKey, 5);

        // THEN
        ParameterNotFoundException exception = assertThrows(ParameterNotFoundException.class, call);
        assertNotNull(exception.getMessage());
        verifyNoInteractions(parameterDefinitionRepository);
        verifyNoInteractions(globalParameterRepository);
    }
}
