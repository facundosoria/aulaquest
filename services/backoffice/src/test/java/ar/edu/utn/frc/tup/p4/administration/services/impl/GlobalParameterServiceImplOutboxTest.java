package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.audit.AdministrativeAuditEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameter;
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
import ar.edu.utn.frc.tup.p4.administration.services.ParameterChangeRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for the outbox wiring of GlobalParameterServiceImpl.update (US-01 T4)")
class GlobalParameterServiceImplOutboxTest {

    @Mock
    private GlobalParameterRepository globalParameterRepository;

    @Mock
    private GlobalParameterHistoryRepository globalParameterHistoryRepository;

    @Mock
    private OrganizationParameterRepository organizationParameterRepository;

    @Mock
    private OrganizationParameterDefinitionRepository organizationParameterDefinitionRepository;

    @Mock
    private OrganizationParameterHistoryRepository organizationParameterHistoryRepository;

    @Mock
    private IdempotencyKeyGuard idempotencyKeyGuard;

    @Mock
    private ParameterChangeRecorder parameterChangeRecorder;

    @Mock
    private AdministrativeAuditPublisher administrativeAuditPublisher;

    @Mock
    private ParameterValidationService parameterValidationService;

    @Mock
    private ParameterDefinitionRepository parameterDefinitionRepository;

    @Mock
    private ParameterCapabilityRepository parameterCapabilityRepository;

    @Mock
    private GlobalParameterMapper parameterMapper;

    @Mock
    private AuditRecorder auditRecorder;

    @InjectMocks
    private GlobalParameterServiceImpl globalParameterService;

    private GlobalParameter sampleParameter;

    private static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @BeforeEach
    void setUp() {
        MockHttpServletRequest servletRequest = new MockHttpServletRequest();
        servletRequest.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(servletRequest));
        sampleParameter = GlobalParameter.builder()
                .id(UUID.randomUUID())
                .paramKey("PAR-13")
                .value(3)
                .version(1)
                .updatedBy("SYSTEM_SEED")
                .updatedAt(LocalDateTime.now().minusDays(1))
                .build();
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("update should record the change with the previous value, after saving and before remembering the key")
    void update_valorValido_registraCambioEnOutboxConValorPrevio() {
        // GIVEN
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(5)
                .reason("Ajuste acordado en reunion pedagogica")
                .build();
        when(idempotencyKeyGuard.findCached("idem-1", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findDefinitionForUpdate("PAR-13")).thenReturn(Optional.of(sampleParameter));
        when(organizationParameterRepository.findForUpdate(ORGANIZATION_ID, "PAR-13"))
                .thenReturn(Optional.empty());
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(call -> call.getArgument(0));
        when(parameterMapper.toDto(any(GlobalParameter.class)))
                .thenReturn(ParameterResponseDto.builder().key("PAR-13").build());

        // WHEN
        globalParameterService.update("PAR-13", request, "idem-1", "usr-admin");

        // THEN
        InOrder order = inOrder(organizationParameterRepository, organizationParameterHistoryRepository,
                parameterChangeRecorder, administrativeAuditPublisher, idempotencyKeyGuard);
        order.verify(organizationParameterRepository).saveAndFlush(any(OrganizationParameter.class));
        order.verify(organizationParameterHistoryRepository).save(any());
        order.verify(parameterChangeRecorder).record(any(GlobalParameter.class), eq(3), eq(ORGANIZATION_ID));
        order.verify(administrativeAuditPublisher).publish(any(AdministrativeAuditEventDto.class), eq(ORGANIZATION_ID));
        order.verify(idempotencyKeyGuard).remember(any(String.class), any(String.class),
                any(ParameterResponseDto.class), eq(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("update should record a null previous value when the parameter had no value")
    void update_valorPrevioNulo_registraCambioConValorPrevioNulo() {
        // GIVEN
        sampleParameter.setValue(null);
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(4)
                .reason("Ajuste de version inicial")
                .build();
        when(idempotencyKeyGuard.findCached("idem-2", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findDefinitionForUpdate("PAR-13")).thenReturn(Optional.of(sampleParameter));
        when(organizationParameterRepository.findForUpdate(ORGANIZATION_ID, "PAR-13"))
                .thenReturn(Optional.empty());
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(call -> call.getArgument(0));
        when(parameterMapper.toDto(any(GlobalParameter.class)))
                .thenReturn(ParameterResponseDto.builder().key("PAR-13").build());

        // WHEN
        globalParameterService.update("PAR-13", request, "idem-2", "usr-admin");

        // THEN
        verify(parameterChangeRecorder).record(any(GlobalParameter.class), isNull(), eq(ORGANIZATION_ID));
        verify(administrativeAuditPublisher).publish(any(AdministrativeAuditEventDto.class), eq(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("update should not record anything when the Idempotency-Key was already processed")
    void update_claveIdempotenteRepetida_noRegistraCambioEnOutbox() {
        // GIVEN
        ParameterResponseDto cached = ParameterResponseDto.builder().key("PAR-13").value(5).version(2).build();
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(5)
                .reason("Reintento por corte de red")
                .build();
        when(idempotencyKeyGuard.findCached("idem-3", ORGANIZATION_ID)).thenReturn(Optional.of(cached));

        // WHEN
        ParameterResponseDto result = globalParameterService.update("PAR-13", request, "idem-3", "usr-admin");

        // THEN
        assertSame(cached, result);
        verifyNoInteractions(parameterChangeRecorder);
        verifyNoInteractions(administrativeAuditPublisher);
    }

    @Test
    @DisplayName("update should not record anything when the parameter does not exist")
    void update_parametroInexistente_noRegistraCambioEnOutbox() {
        // GIVEN
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(5)
                .reason("Parametro que no existe")
                .build();
        when(idempotencyKeyGuard.findCached("idem-4", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findDefinitionForUpdate("PAR-99")).thenReturn(Optional.empty());

        // WHEN & THEN
        assertThrows(ParameterNotFoundException.class,
                () -> globalParameterService.update("PAR-99", request, "idem-4", "usr-admin"));
        verifyNoInteractions(parameterChangeRecorder);
        verifyNoInteractions(administrativeAuditPublisher);
    }

    @Test
    @DisplayName("update should not record anything when the value is out of range")
    void update_valorFueraDeRango_noRegistraCambioEnOutbox() {
        // GIVEN
        GlobalParameter param18 = GlobalParameter.builder().paramKey("PAR-18").value(5).version(1).build();
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(-5)
                .reason("Valor negativo invalido")
                .build();
        when(idempotencyKeyGuard.findCached("idem-5", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findDefinitionForUpdate("PAR-18")).thenReturn(Optional.of(param18));
        doThrow(new InvalidParameterValueException("Value out of range"))
                .when(parameterValidationService).validateOrThrow(eq("PAR-18"), any());

        // WHEN & THEN
        assertThrows(InvalidParameterValueException.class,
                () -> globalParameterService.update("PAR-18", request, "idem-5", "usr-admin"));
        verifyNoInteractions(parameterChangeRecorder);
        verifyNoInteractions(administrativeAuditPublisher);
    }
}
