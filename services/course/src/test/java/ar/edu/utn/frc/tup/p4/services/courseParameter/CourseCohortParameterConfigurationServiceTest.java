package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterClient;
import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterException;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterConfigurationResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterEffectiveValueDto;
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
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortMembershipResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortParameterConfigurationServiceTest {

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private CourseCohortParameterOverrideRepository overrideRepository;

    @Mock
    private CohortMembershipResolver membershipResolver;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private BackofficeParameterCache defaults;

    @Mock
    private BackofficeParameterClient backofficeClient;

    @Mock
    private ApplicationEventPublisher applicationEvents;

    private CourseCohortParameterConfigurationService service;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        service = new CourseCohortParameterConfigurationService(
                cohortRepository,
                overrideRepository,
                membershipResolver,
                currentUserProvider,
                defaults,
                backofficeClient,
                applicationEvents
        );

        cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setCourseParametersRevision(3);
        cohort.setCourseBase(TestOrganization.courseBase(null, "Parameter test"));
    }

    private void mockCourseDefaults() {
        List<BackofficeParameterResponse> parameters = List.of("PAR-01", "PAR-02").stream().map(key -> {
            BackofficeParameterResponse resp = new BackofficeParameterResponse();
            resp.setKey(key);
            resp.setValue("default-value-" + key);
            resp.setVersion(1);
            resp.setParameterType("COURSE");
            return resp;
        }).toList();
        when(defaults.getAll(TestOrganization.ID)).thenReturn(parameters);
    }
    @Test
    void getThrowsForbiddenWhenCannotRead() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, null, false, false));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.get(cohortId));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void getThrowsNotFoundWhenCohortNotFound() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.PROFESSOR, true, false));
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        CourseException ex = assertThrows(CourseException.class, () -> service.get(cohortId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND, ex.getCode());
    }

    @Test
    void serviceReadTreatsInactiveCohortAsNotFound() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        CourseException ex = assertThrows(CourseException.class, () -> service.getForService(cohortId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND, ex.getCode());
    }

    @Test
    void getThrowsServiceUnavailableWhenCourseDefaultsNotLoaded() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.PROFESSOR, true, false));
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(overrideRepository.findAllByCourseCohortId(cohortId)).thenReturn(List.of());
        when(defaults.getAll(TestOrganization.ID)).thenThrow(new BackofficeParameterException(
                "Backoffice is not available", HttpStatus.SERVICE_UNAVAILABLE));

        BackofficeParameterException ex = assertThrows(BackofficeParameterException.class,
                () -> service.get(cohortId));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
    }

    @Test
    void serviceReadResolvesOnlyTheRequestedKey() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        BackofficeParameterResponse parameter = new BackofficeParameterResponse();
        parameter.setKey("PAR-09");
        parameter.setValue(List.of(100, 250, 500));
        parameter.setVersion(7);
        when(defaults.get(TestOrganization.ID, "PAR-09")).thenReturn(Optional.of(parameter));
        when(overrideRepository.findByCourseCohortIdAndParamKey(cohortId, "PAR-09"))
                .thenReturn(Optional.empty());

        CourseParameterEffectiveValueDto value = service.getForService(cohortId, "PAR-09");

        assertEquals("PAR-09", value.getKey());
        assertEquals(7, value.getGlobalVersion());
        verify(overrideRepository, never()).findAllByCourseCohortId(cohortId);
    }

    @Test
    void getReturnsEffectiveValuesWithOverridesAndDefaults() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.PROFESSOR, true, false));
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));

        CourseCohortParameterOverride override = new CourseCohortParameterOverride();
        override.setParamKey("PAR-01");
        override.setValue("\"overridden_val\"");
        override.setBasedOnGlobalVersion(1);
        override.setUpdatedBy(userId);
        override.setUpdatedAt(LocalDateTime.now());
        when(overrideRepository.findAllByCourseCohortId(cohortId)).thenReturn(List.of(override));

        mockCourseDefaults();

        CourseParameterConfigurationResponseDto response = service.get(cohortId);
        assertNotNull(response);
        assertEquals(cohortId, response.getCourseCohortId());
        assertEquals(3, response.getRevision());
        assertTrue(response.getParameters().containsKey("PAR-01"));
        assertEquals(CourseCohortParameterConfigurationService.OVERRIDDEN_MODE,
                response.getParameters().get("PAR-01").getMode().getValue());
        assertEquals("overridden_val", response.getParameters().get("PAR-01").getValue().orElse(null));
        assertEquals(CourseCohortParameterConfigurationService.DEFAULT_MODE,
                response.getParameters().get("PAR-02").getMode().getValue());
    }

    @Test
    void getForServiceReturnsEffectiveValues() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));

        CourseParameterConfigurationResponseDto response = service.getForService(cohortId);
        assertNotNull(response);
        assertEquals(3, response.getRevision());
    }

    @Test
    void getIncludesCourseKeysCreatedAfterThisServiceWasCompiled() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.PROFESSOR, true, false));
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(overrideRepository.findAllByCourseCohortId(cohortId)).thenReturn(List.of());
        BackofficeParameterResponse dynamic = new BackofficeParameterResponse();
        dynamic.setKey("t02.quiz.max_attempts");
        dynamic.setParameterType("COURSE");
        dynamic.setValue(3);
        dynamic.setVersion(1);
        when(defaults.getAll(TestOrganization.ID)).thenReturn(List.of(dynamic));

        CourseParameterConfigurationResponseDto response = service.get(cohortId);

        assertEquals(3, response.getParameters().get("t02.quiz.max_attempts").getValue().orElse(null));
        assertEquals(CourseCohortParameterConfigurationService.DEFAULT_MODE,
                response.getParameters().get("t02.quiz.max_attempts").getMode().getValue());
    }

    @Test
    void getForServiceSingleParamThrowsBadRequestWhenKeyNotAllowed() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.getForService(cohortId, "UNKNOWN-KEY"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void getForServiceSingleParamThrowsServiceUnavailableWhenDefaultMissing() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(defaults.get(TestOrganization.ID, "PAR-01")).thenThrow(new BackofficeParameterException(
                "Backoffice is not available", HttpStatus.SERVICE_UNAVAILABLE));

        BackofficeParameterException ex = assertThrows(BackofficeParameterException.class,
                () -> service.getForService(cohortId, "PAR-01"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
    }

    @Test
    void getForServiceSingleParamReturnsEffectiveValue() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        BackofficeParameterResponse parameter = new BackofficeParameterResponse();
        parameter.setKey("PAR-01");
        parameter.setValue("default-value-PAR-01");
        parameter.setVersion(1);
        when(defaults.get(TestOrganization.ID, "PAR-01")).thenReturn(Optional.of(parameter));

        CourseParameterEffectiveValueDto dto = service.getForService(cohortId, "PAR-01");
        assertNotNull(dto);
        assertEquals("PAR-01", dto.getKey());
        assertEquals("default-value-PAR-01", dto.getValue().orElse(null));
        assertEquals(CourseCohortParameterConfigurationService.DEFAULT_MODE, dto.getMode().getValue());
    }

    @Test
    void updateThrowsForbiddenWhenCannotWrite() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.STUDENT, true, false));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.update(cohortId, new CourseParameterConfigurationRequestDto(), "\"3\""));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void updateThrowsNotFoundWhenLockedActiveCohortNotFound() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.update(cohortId, new CourseParameterConfigurationRequestDto(), "\"3\""));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void updateThrowsConflictWhenCohortArchived() {
        cohort.setStatus(CohortStatus.ARCHIVED);
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ARCHIVED, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.update(cohortId, new CourseParameterConfigurationRequestDto(), "\"3\""));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void updateThrowsPreconditionRequiredWhenIfMatchNullOrBlank() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));

        ResponseStatusException ex1 = assertThrows(ResponseStatusException.class,
                () -> service.update(cohortId, new CourseParameterConfigurationRequestDto(), null));
        assertEquals(HttpStatus.PRECONDITION_REQUIRED, ex1.getStatusCode());

        ResponseStatusException ex2 = assertThrows(ResponseStatusException.class,
                () -> service.update(cohortId, new CourseParameterConfigurationRequestDto(), "   "));
        assertEquals(HttpStatus.PRECONDITION_REQUIRED, ex2.getStatusCode());
    }

    @Test
    void updateThrowsBadRequestWhenIfMatchFormatInvalid() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.update(cohortId, new CourseParameterConfigurationRequestDto(), "*"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void updateThrowsConflictWhenIfMatchRevisionMismatch() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.update(cohortId, new CourseParameterConfigurationRequestDto(), "\"2\""));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void updateThrowsBadRequestWhenRequestNullOrParametersEmpty() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));

        assertThrows(ResponseStatusException.class, () -> service.update(cohortId, null, "\"3\""));

        CourseParameterConfigurationRequestDto emptyReq = new CourseParameterConfigurationRequestDto();
        assertThrows(ResponseStatusException.class, () -> service.update(cohortId, emptyReq, "\"3\""));

        emptyReq.setParameters(Map.of());
        assertThrows(ResponseStatusException.class, () -> service.update(cohortId, emptyReq, "\"3\""));
    }

    @Test
    void updateThrowsBadRequestWhenKeyNotAllowed() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));

        CourseParameterConfigurationRequestDto req = new CourseParameterConfigurationRequestDto();
        req.setParameters(Map.of("UNKNOWN_KEY", "value"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.update(cohortId, req, "\"3\""));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void updateThrowsBadRequestWhenValidationFails() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));

        BackofficeParameterResponse global = new BackofficeParameterResponse();
        global.setKey("PAR-01");
        global.setVersion(2);
        when(defaults.get(TestOrganization.ID, "PAR-01")).thenReturn(Optional.of(global));

        when(backofficeClient.validate("PAR-01", "invalid_val", TestOrganization.ID)).thenReturn(null);

        CourseParameterConfigurationRequestDto req = new CourseParameterConfigurationRequestDto();
        req.setParameters(Map.of("PAR-01", "invalid_val"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.update(cohortId, req, "\"3\""));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("value is invalid"));
    }

    @Test
    void updateThrowsBadRequestWhenValidationErrorsReturned() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));

        BackofficeParameterResponse global = new BackofficeParameterResponse();
        global.setKey("PAR-01");
        global.setVersion(2);
        when(defaults.get(TestOrganization.ID, "PAR-01")).thenReturn(Optional.of(global));

        BackofficeParameterValidationResponse valResp = new BackofficeParameterValidationResponse();
        valResp.setValid(false);
        BackofficeParameterValidationResponse.ValidationError error = new BackofficeParameterValidationResponse.ValidationError();
        error.setField("fieldA");
        error.setMessage("must not be null");
        valResp.setErrors(List.of(error));
        when(backofficeClient.validate("PAR-01", "invalid_val", TestOrganization.ID)).thenReturn(valResp);

        CourseParameterConfigurationRequestDto req = new CourseParameterConfigurationRequestDto();
        req.setParameters(Map.of("PAR-01", "invalid_val"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.update(cohortId, req, "\"3\""));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("fieldA: must not be null"));
    }

    @Test
    void updateSuccessfullySavesNewOverrideAndUpdatesRevision() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(userId);

        BackofficeParameterResponse global = new BackofficeParameterResponse();
        global.setKey("PAR-01");
        global.setVersion(2);
        when(defaults.get(TestOrganization.ID, "PAR-01")).thenReturn(Optional.of(global));

        BackofficeParameterValidationResponse valResp = new BackofficeParameterValidationResponse();
        valResp.setValid(true);
        valResp.setGlobalVersion(2);
        when(backofficeClient.validate("PAR-01", "valid_val", TestOrganization.ID)).thenReturn(valResp);
        when(overrideRepository.findByCourseCohortIdAndParamKey(cohortId, "PAR-01")).thenReturn(Optional.empty());

        CourseParameterConfigurationRequestDto req = new CourseParameterConfigurationRequestDto();
        Map<String, Object> params = new HashMap<>();
        params.put("PAR-01", "valid_val");
        req.setParameters(params);

        mockCourseDefaults();

        CourseCohortParameterOverride savedOverride = new CourseCohortParameterOverride();
        savedOverride.setParamKey("PAR-01");
        savedOverride.setValue("\"valid_val\"");
        when(overrideRepository.findAllByCourseCohortId(cohortId)).thenReturn(List.of(savedOverride));

        CourseParameterConfigurationResponseDto response = service.update(cohortId, req, "\"3\"");
        assertNotNull(response);
        verify(backofficeClient).validate("PAR-01", "valid_val", TestOrganization.ID);
        assertEquals(4, cohort.getCourseParametersRevision());
        verify(overrideRepository).save(any(CourseCohortParameterOverride.class));
        verify(cohortRepository).saveAndFlush(cohort);
        verify(applicationEvents).publishEvent((Object) org.mockito.ArgumentMatchers.argThat((Object event) ->
                event instanceof ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseParametersChanged changed
                        && changed.courseCohortId().equals(cohortId)
                        && changed.revision() == 4
                        && changed.changedKeys().equals(List.of("PAR-01"))));
    }

    @Test
    void restoreThrowsBadRequestWhenKeyNotAllowed() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.restore(cohortId, "NOT_ALLOWED", "\"3\""));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void restoreDeletesExistingOverrideAndUpdatesRevision() {
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ACTIVE, CohortMembershipRole.GESTOR, true, true));
        when(cohortRepository.findByIdAndActiveTrueForParameterUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(userId);

        BackofficeParameterResponse global = new BackofficeParameterResponse();
        global.setKey("PAR-01");
        when(defaults.get(TestOrganization.ID, "PAR-01")).thenReturn(Optional.of(global));

        CourseCohortParameterOverride existingOverride = new CourseCohortParameterOverride();
        existingOverride.setParamKey("PAR-01");
        when(overrideRepository.findByCourseCohortIdAndParamKey(cohortId, "PAR-01"))
                .thenReturn(Optional.of(existingOverride));

        mockCourseDefaults();
        when(overrideRepository.findAllByCourseCohortId(cohortId)).thenReturn(List.of());

        CourseParameterConfigurationResponseDto response = service.restore(cohortId, "PAR-01", "\"3\"");
        assertNotNull(response);
        assertEquals(4, cohort.getCourseParametersRevision());
        verify(overrideRepository).delete(existingOverride);
        verify(cohortRepository).saveAndFlush(cohort);
    }
}
