package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.mappers.GlobalParameterMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCapabilityRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditPublisher;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterChangeRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ParameterValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.ArrayValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.BooleanValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.DecimalValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.IntegerValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.JsonStructureValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.StringValidationStrategy;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

/**
 * The PUT of a global parameter with the real validation service and the real
 * strategies: a rejected value answers 400 or 422 with the message of its
 * rule and nothing is written.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("GlobalParameterServiceImpl.update with the real validation")
class GlobalParameterUpdateValidationTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");

    /** Definitions as V35 seeds them, for the keys of these scenarios. */
    private static final Map<String, ParameterDefinition> DEFINITIONS = seededDefinitions();

    @Mock
    private GlobalParameterRepository globalParameterRepository;

    @Mock
    private OrganizationParameterRepository organizationParameterRepository;

    @Mock
    private OrganizationParameterHistoryRepository organizationParameterHistoryRepository;

    @Mock
    private OrganizationParameterDefinitionRepository organizationParameterDefinitionRepository;

    @Mock
    private IdempotencyKeyGuard idempotencyKeyGuard;

    @Mock
    private ParameterChangeRecorder parameterChangeRecorder;

    @Mock
    private AdministrativeAuditPublisher administrativeAuditPublisher;

    @Mock
    private ParameterDefinitionRepository parameterDefinitionRepository;

    @Mock
    private ParameterCapabilityRepository parameterCapabilityRepository;

    @Mock
    private GlobalParameterHistoryRepository globalParameterHistoryRepository;

    /** Transactional audit entry boundary. */
    @Mock
    private AuditRecorder auditRecorder;

    private GlobalParameterServiceImpl service;

    @BeforeEach
    void setUp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        List<ParameterValidationStrategy> strategies = List.of(
                new IntegerValidationStrategy(),
                new DecimalValidationStrategy(),
                new BooleanValidationStrategy(),
                new StringValidationStrategy(),
                new ArrayValidationStrategy(),
                new JsonStructureValidationStrategy());
        ParameterValidationServiceImpl validation =
                new ParameterValidationServiceImpl(strategies, parameterDefinitionRepository);
        service = new GlobalParameterServiceImpl(globalParameterRepository, organizationParameterRepository,
                organizationParameterHistoryRepository,
                organizationParameterDefinitionRepository, new GlobalParameterMapper(), idempotencyKeyGuard, parameterChangeRecorder,
                administrativeAuditPublisher, validation,
                parameterDefinitionRepository, parameterCapabilityRepository, globalParameterHistoryRepository,
                auditRecorder);
        org.mockito.Mockito.lenient().when(idempotencyKeyGuard.findCached(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(ORGANIZATION_ID))).thenReturn(Optional.empty());
        lenient().when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @ParameterizedTest(name = "{0}: {4}")
    @MethodSource("rejectedValues")
    @DisplayName("update should reject the value with the status and message of its rule and write nothing")
    void update_invalidValue_isRejectedAndNothingIsWritten(String key, Object value,
                                                           Class<? extends RuntimeException> expected,
                                                           String expectedMessage, String scenario) {
        // GIVEN
        givenStoredParameter(key);
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(value).reason("Change").build();

        // WHEN
        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> service.update(key, request, "k", "admin"));

        // THEN
        assertEquals(expected, thrown.getClass(), scenario);
        assertEquals(expectedMessage, messageOf(thrown), scenario);
        verifyNothingWasWritten();
    }

    @Test
    @DisplayName("update should accept a valid value and write it")
    void update_validValue_isAcceptedAndWritten() {
        // GIVEN
        String key = "PAR-13";
        givenStoredParameter(key);
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(5).reason("Change").build();

        // WHEN
        ParameterResponseDto response = service.update(key, request, "k", "admin");

        // THEN
        assertEquals(5, response.getValue());
        verify(organizationParameterRepository).saveAndFlush(any(OrganizationParameter.class));
    }

    @Test
    @DisplayName("update should answer not found when the key has no definition and write nothing")
    void update_keyWithoutDefinition_isNotFoundAndNothingIsWritten() {
        // GIVEN: the global parameter exists but no definition describes it
        String key = "PAR-13";
        when(globalParameterRepository.findDefinitionForUpdate(key)).thenReturn(Optional.of(storedParameter(key)));
        when(parameterDefinitionRepository.findById(key)).thenReturn(Optional.empty());
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(5).reason("Change").build();

        // WHEN
        ParameterNotFoundException thrown = assertThrows(ParameterNotFoundException.class,
                () -> service.update(key, request, "k", "admin"));

        // THEN
        assertEquals("Parameter not found with key: " + key, thrown.getMessage());
        verifyNothingWasWritten();
    }

    private static Stream<Arguments> rejectedValues() {
        Class<InvalidParameterValueException> badRequest = InvalidParameterValueException.class;
        Class<BusinessRuleViolationException> unprocessable = BusinessRuleViolationException.class;
        String par13 = "Value for PAR-13 must be an integer between 1 and 2147483647";
        String par04 = "Value for PAR-04 must be an integer between 0 and 100";
        String par19 = "Value for PAR-19 must be an integer between 0 and 100";
        String par20 = "Value for PAR-20 must be an integer between 1 and 168";
        String par22 = "Value for PAR-22 must be an integer between 1 and 20";
        String par23 = "Value for PAR-23 must be an integer between 1 and 120";
        return Stream.of(
                Arguments.of("PAR-13", null, badRequest, "Parameter value cannot be null for PAR-13", "null value"),
                Arguments.of("PAR-13", 2.5, badRequest, par13, "decimal where a whole number is needed"),
                Arguments.of("PAR-13", 0, badRequest, par13, "zero below the minimum"),
                Arguments.of("PAR-04", -0.01, badRequest, par04, "negative percentage"),
                Arguments.of("PAR-04", 100.01, badRequest, par04, "percentage above 100"),
                Arguments.of("PAR-04", 15.5, badRequest, par04, "decimal percentage"),
                Arguments.of("PAR-10", "25", badRequest,
                        "Value for PAR-10 must be an integer number, got: String", "text for a numeric parameter"),
                Arguments.of("PAR-15", "   ", badRequest,
                        "Value for PAR-15 must be a non-blank string", "blank text"),
                Arguments.of("PAR-15", 123, badRequest,
                        "Value for PAR-15 must be a text string, got: Integer", "number for a text parameter"),
                Arguments.of("PAR-19", -0.1, badRequest, par19, "negative decimal percentage"),
                Arguments.of("PAR-19", 100.1, badRequest, par19, "decimal percentage above 100"),
                Arguments.of("PAR-20", 0, badRequest, par20, "below 1 hour"),
                Arguments.of("PAR-20", 169, badRequest, par20, "above 168 hours"),
                Arguments.of("PAR-20", 12.5, badRequest, par20, "decimal hours"),
                Arguments.of("PAR-22", 0, badRequest, par22, "below 1 challenge"),
                Arguments.of("PAR-22", 21, badRequest, par22, "above 20 challenges"),
                Arguments.of("PAR-23", 0, badRequest, par23, "below 1 minute"),
                Arguments.of("PAR-23", 121, badRequest, par23, "above 120 minutes"),
                Arguments.of("PAR-01", Map.of(), badRequest,
                        "Value structure for PAR-01 cannot be empty", "empty map"),
                Arguments.of("PAR-01", difficulties(1000, 250, 500), unprocessable,
                        "XP values for PAR-01 must increase from easy to medium to hard",
                        "easy above medium and hard"));
    }

    // The 422 carries its text in getReason(); getMessage() adds the status.
    private static String messageOf(RuntimeException thrown) {
        return thrown instanceof BusinessRuleViolationException rule ? rule.getReason() : thrown.getMessage();
    }

    private static Map<String, Object> difficulties(int easy, int medium, int hard) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("easy", easy);
        value.put("medium", medium);
        value.put("hard", hard);
        return value;
    }

    private static Map<String, ParameterDefinition> seededDefinitions() {
        Map<String, ParameterDefinition> definitions = new LinkedHashMap<>();
        definitions.put("PAR-04", integerDefinition("PAR-04", 0, 100));
        definitions.put("PAR-10", integerDefinition("PAR-10", 0, 100));
        definitions.put("PAR-19", integerDefinition("PAR-19", 0, 100));
        definitions.put("PAR-13", integerDefinition("PAR-13", 1, Integer.MAX_VALUE));
        definitions.put("PAR-20", integerDefinition("PAR-20", 1, 168));
        definitions.put("PAR-22", integerDefinition("PAR-22", 1, 20));
        definitions.put("PAR-23", integerDefinition("PAR-23", 1, 120));
        definitions.put("PAR-15", definition("PAR-15", "STRING", mapOf("type", "string", "min_length", 1)));
        definitions.put("PAR-01", definition("PAR-01", "OBJECT", mapOf("type", "object", "rule", "difficulty_xp")));
        return definitions;
    }

    private static ParameterDefinition integerDefinition(String key, int min, int max) {
        return definition(key, "INTEGER", mapOf("min", min, "max", max));
    }

    private static ParameterDefinition definition(String key, String valueType, Map<String, Object> rules) {
        return ParameterDefinition.builder()
                .paramKey(key)
                .valueType(valueType)
                .validationRules(rules)
                .scope("ORGANIZATION")
                .build();
    }

    private static Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private static GlobalParameter storedParameter(String key) {
        return GlobalParameter.builder().paramKey(key).value(1).version(1).build();
    }

    private void givenStoredParameter(String key) {
        lenient().when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(storedParameter(key)));
        when(globalParameterRepository.findDefinitionForUpdate(key)).thenReturn(Optional.of(storedParameter(key)));
        when(parameterDefinitionRepository.findById(key)).thenReturn(Optional.of(DEFINITIONS.get(key)));
    }

    private void verifyNothingWasWritten() {
        verify(globalParameterRepository, never()).saveAndFlush(any());
        verify(organizationParameterRepository, never()).saveAndFlush(any());
        verify(organizationParameterHistoryRepository, never()).save(any());
        verifyNoInteractions(parameterChangeRecorder, administrativeAuditPublisher);
    }
}
