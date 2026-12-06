package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.CourseParameterConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterConfigurationResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterEffectiveValueDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterValueDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseParameter.CourseCohortParameterConfigurationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortParameterConfigurationControllerTest {

    @Mock
    private CourseCohortParameterConfigurationService service;

    @Mock
    private CurrentUserProvider currentUserProvider;

    private CourseCohortParameterConfigurationController controller;

    private final UUID cohortId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        controller = new CourseCohortParameterConfigurationController(service, currentUserProvider);
    }

    @Test
    void getConfigurationReturnsServiceForServiceWhenCallerHasRoleMS() {
        when(currentUserProvider.hasRole("MS")).thenReturn(true);
        CourseParameterConfigurationResponseDto dto = new CourseParameterConfigurationResponseDto();
        dto.setRevision(5L);
        when(service.getForService(cohortId)).thenReturn(dto);

        ResponseEntity<CourseParameterConfigurationResponseDto> response =
                controller.getCourseCohortParameterConfiguration(cohortId);

        assertThat(response.getBody()).isSameAs(dto);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"5\"");
    }

    @Test
    void getConfigurationReturnsRegularServiceWhenCallerIsNotMS() {
        when(currentUserProvider.hasRole("MS")).thenReturn(false);
        CourseParameterConfigurationResponseDto dto = new CourseParameterConfigurationResponseDto();
        dto.setRevision(3L);
        when(service.get(cohortId)).thenReturn(dto);

        ResponseEntity<CourseParameterConfigurationResponseDto> response =
                controller.getCourseCohortParameterConfiguration(cohortId);

        assertThat(response.getBody()).isSameAs(dto);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"3\"");
    }

    @Test
    void getParameterReturnsValueForServiceWhenCallerHasRoleMS() {
        when(currentUserProvider.hasRole("MS")).thenReturn(true);
        CourseParameterEffectiveValueDto dto = new CourseParameterEffectiveValueDto()
                .courseCohortId(cohortId)
                .key("max_students")
                .value(50)
                .globalVersion(1)
                .mode(CourseParameterEffectiveValueDto.ModeEnum.DEFAULT)
                .overridden(true)
                .basedOnGlobalVersion(1)
                .updatedBy(UUID.randomUUID())
                .updatedAt(OffsetDateTime.now())
                .configurationRevision(3L);
        when(service.getForService(cohortId, "max_students")).thenReturn(dto);

        ResponseEntity<CourseParameterEffectiveValueDto> response =
                controller.getCourseCohortParameter(cohortId, "max_students");

        assertThat(response.getBody()).isSameAs(dto);
    }

    @Test
    void getParameterReturnsValueWhenFoundForRegularCaller() {
        when(currentUserProvider.hasRole("MS")).thenReturn(false);

        CourseParameterValueDto paramValue = new CourseParameterValueDto()
                .value(100)
                .globalVersion(2)
                .mode(CourseParameterValueDto.ModeEnum.DEFAULT)
                .overridden(false)
                .basedOnGlobalVersion(2)
                .updatedBy(UUID.randomUUID())
                .updatedAt(OffsetDateTime.now());

        CourseParameterConfigurationResponseDto config = new CourseParameterConfigurationResponseDto();
        config.setRevision(4L);
        config.setParameters(Map.of("passing_grade", paramValue));

        when(service.get(cohortId)).thenReturn(config);

        ResponseEntity<CourseParameterEffectiveValueDto> response =
                controller.getCourseCohortParameter(cohortId, "passing_grade");

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getKey()).isEqualTo("passing_grade");
        assertThat(response.getBody().getValue().get()).isEqualTo(100);
        assertThat(response.getBody().getConfigurationRevision()).isEqualTo(4L);
    }

    @Test
    void getParameterThrowsBadRequestWhenParameterNotFoundInConfiguration() {
        when(currentUserProvider.hasRole("MS")).thenReturn(false);

        CourseParameterConfigurationResponseDto config = new CourseParameterConfigurationResponseDto();
        config.setRevision(1L);
        config.setParameters(Map.of());

        when(service.get(cohortId)).thenReturn(config);

        assertThrows(ResponseStatusException.class, () ->
                controller.getCourseCohortParameter(cohortId, "unknown_param"));
    }

    @Test
    void putConfigurationDelegatesToServiceAndReturnsETag() {
        CourseParameterConfigurationRequestDto req = new CourseParameterConfigurationRequestDto();
        CourseParameterConfigurationResponseDto resp = new CourseParameterConfigurationResponseDto();
        resp.setRevision(7L);

        when(service.update(cohortId, req, "\"6\"")).thenReturn(resp);

        ResponseEntity<CourseParameterConfigurationResponseDto> response =
                controller.putCourseCohortParameterConfiguration(cohortId, "\"6\"", req);

        assertThat(response.getBody()).isSameAs(resp);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"7\"");
    }

    @Test
    void patchConfigurationDelegatesToServiceAndReturnsETag() {
        CourseParameterConfigurationRequestDto req = new CourseParameterConfigurationRequestDto();
        CourseParameterConfigurationResponseDto resp = new CourseParameterConfigurationResponseDto();
        resp.setRevision(8L);

        when(service.update(cohortId, req, "\"7\"")).thenReturn(resp);

        ResponseEntity<CourseParameterConfigurationResponseDto> response =
                controller.patchCourseCohortParameterConfiguration(cohortId, "\"7\"", req);

        assertThat(response.getBody()).isSameAs(resp);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"8\"");
    }

    @Test
    void restoreParameterDefaultDelegatesToServiceAndReturnsETag() {
        CourseParameterConfigurationResponseDto resp = new CourseParameterConfigurationResponseDto();
        resp.setRevision(9L);

        when(service.restore(cohortId, "allow_late_submissions", "\"8\"")).thenReturn(resp);

        ResponseEntity<CourseParameterConfigurationResponseDto> response =
                controller.restoreCourseCohortParameterDefault(cohortId, "allow_late_submissions", "\"8\"");

        assertThat(response.getBody()).isSameAs(resp);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"9\"");
    }
}
