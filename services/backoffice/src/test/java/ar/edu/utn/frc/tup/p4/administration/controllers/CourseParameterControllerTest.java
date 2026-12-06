package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.CourseParameterDefaultDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.CourseParameterService;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("CourseParameterController Tests")
class CourseParameterControllerTest {

    private static final String BASE_URL = "/api/administration/parameters";

    @Mock
    private CourseParameterService courseParameterService;

    @InjectMocks
    private CourseParameterController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private CourseParameterDefaultDto courseDefault() {
        CourseParameterDefaultDto dto = new CourseParameterDefaultDto();
        dto.setKey("PAR-12");
        dto.setVersion(4);
        dto.setValueType("OBJECT");
        dto.setParameterType("COURSE");
        dto.setConstraints(Map.of("min", 1, "max", 10));
        return dto;
    }

    @Test
    @DisplayName("GET course-defaults returns 200 with snake_case fields")
    void getCourseDefaults_courseParameters_returnsOkSnakeCase() throws Exception {
        // GIVEN
        CourseParameterDefaultDto dto = courseDefault();
        when(courseParameterService.getCourseDefaults()).thenReturn(List.of(dto));

        // WHEN
        ResultActions result = mockMvc.perform(get(BASE_URL + "/course-defaults"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$[0].key").value("PAR-12"))
                .andExpect(jsonPath("$[0].value_type").value("OBJECT"))
                .andExpect(jsonPath("$[0].parameter_type").value("COURSE"))
                .andExpect(jsonPath("$[0].constraints.min").value(1))
                .andExpect(jsonPath("$[0].constraints.max").value(10));
    }

    @Test
    @DisplayName("GET course-defaults with status filter returns 200")
    void getCourseDefaults_withStatus_delegatesToService() throws Exception {
        // GIVEN
        CourseParameterDefaultDto dto = courseDefault();
        when(courseParameterService.getCourseDefaults("DEPRECATED")).thenReturn(List.of(dto));

        // WHEN
        ResultActions result = mockMvc.perform(get(BASE_URL + "/course-defaults").param("status", "DEPRECATED"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$[0].key").value("PAR-12"));
        verify(courseParameterService).getCourseDefaults("DEPRECATED");
    }

    @Test
    @DisplayName("GET course-defaults/{key} returns 200")
    void getCourseDefault_courseKey_returnsOk() throws Exception {
        // GIVEN
        when(courseParameterService.getCourseDefault("PAR-12"))
                .thenReturn(courseDefault());

        // WHEN
        ResultActions result = mockMvc.perform(get(BASE_URL + "/course-defaults/PAR-12"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("PAR-12"))
                .andExpect(jsonPath("$.parameter_type").value("COURSE"))
                .andExpect(jsonPath("$.constraints.max").value(10));
    }

    @Test
    @DisplayName("GET course-defaults/{key} returns 404 for a SYSTEM or unknown key")
    void getCourseDefault_systemKey_returnsNotFound() throws Exception {
        // GIVEN
        when(courseParameterService.getCourseDefault("PAR-06")).thenThrow(new ParameterNotFoundException("PAR-06"));

        // WHEN
        ResultActions result = mockMvc.perform(get(BASE_URL + "/course-defaults/PAR-06"));

        // THEN
        result.andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST {key}/validate returns 200 with valid false, errors and global_version")
    void validate_invalidValue_returnsOkWithErrors() throws Exception {
        // GIVEN
        ValidationError error = ValidationError.builder()
                .field("value").code("OUT_OF_RANGE").message("must be between 1 and 10").build();
        when(courseParameterService.validateCourseOverride("PAR-12", -5))
                .thenReturn(ValidationResult.invalid(List.of(error), 4));

        // WHEN
        ResultActions result = mockMvc.perform(post(BASE_URL + "/PAR-12/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":-5}"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors[0].code").value("OUT_OF_RANGE"))
                .andExpect(jsonPath("$.global_version").value(4));
    }

    @Test
    @DisplayName("POST {key}/validate returns 200 with valid true")
    void validate_validValue_returnsOkValid() throws Exception {
        // GIVEN
        when(courseParameterService.validateCourseOverride("PAR-12", 5)).thenReturn(ValidationResult.valid(4));

        // WHEN
        ResultActions result = mockMvc.perform(post(BASE_URL + "/PAR-12/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":5}"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.errors").isEmpty());
        verify(courseParameterService).validateCourseOverride("PAR-12", 5);
    }

    @Test
    @DisplayName("POST {key}/validate returns 404 for a SYSTEM or unknown key")
    void validate_systemKey_returnsNotFound() throws Exception {
        // GIVEN
        when(courseParameterService.validateCourseOverride("PAR-06", 5))
                .thenThrow(new ParameterNotFoundException("PAR-06"));

        // WHEN
        ResultActions result = mockMvc.perform(post(BASE_URL + "/PAR-06/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":5}"));

        // THEN
        result.andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST {key}/validate with null JSON body passes null value to service")
    void validate_nullBody_passesNullToService() throws Exception {
        // GIVEN
        ValidationError error = ValidationError.builder()
                .field("value").code("EMPTY_VALUE").message("Parameter value cannot be null").build();
        when(courseParameterService.validateCourseOverride("PAR-12", null))
                .thenReturn(ValidationResult.invalid(List.of(error), 4));

        // WHEN
        ResultActions result = mockMvc.perform(post(BASE_URL + "/PAR-12/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("null"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors[0].code").value("EMPTY_VALUE"));
        verify(courseParameterService).validateCourseOverride("PAR-12", null);
    }
}
