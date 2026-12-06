package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterDefinitionService;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ParameterDefinitionController Tests")
class ParameterDefinitionControllerTest {

    private static final String BASE_URL = "/api/administration/parameters";

    @Mock
    private ParameterDefinitionService parameterDefinitionService;

    @InjectMocks
    private ParameterDefinitionController controller;

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("POST /api/administration/parameters should create definition and return 201")
    void createDefinition_validPayload_returnsCreated() throws Exception {
        // GIVEN
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("t10.unit.characters_limit")
                .name("Character limit per unit")
                .description("Limit for roadmap units")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .defaultValue(250)
                .build();

        ParameterDefinitionResponseDto responseDto = ParameterDefinitionResponseDto.builder()
                .paramKey("t10.unit.characters_limit")
                .name("Character limit per unit")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .defaultValue(250)
                .status("ACTIVE")
                .build();

        when(parameterDefinitionService.createDefinition(any(ParameterDefinitionRequestDto.class), eq("admin-user")))
                .thenReturn(responseDto);

        // WHEN / THEN
        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-User-Id", "admin-user")
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.param_key").value("t10.unit.characters_limit"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.default_value").value(250));

        verify(parameterDefinitionService).createDefinition(any(ParameterDefinitionRequestDto.class), eq("admin-user"));
    }

    @Test
    @DisplayName("POST /api/administration/parameters should return 400 when body is invalid")
    void createDefinition_invalidPayload_returnsBadRequest() throws Exception {
        // GIVEN: request with blank paramKey and null defaultValue
        ParameterDefinitionRequestDto invalidRequest = ParameterDefinitionRequestDto.builder()
                .paramKey("")
                .name("")
                .ownerMicroservice("")
                .parameterType("INVALID_TYPE")
                .valueType("INVALID_VALUE_TYPE")
                .defaultValue(null)
                .build();

        // WHEN / THEN
        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/administration/parameters/definitions should return 200 with list of definitions")
    void getAllDefinitions_happyPath_returnsOk() throws Exception {
        // GIVEN
        ParameterDefinitionResponseDto dto = ParameterDefinitionResponseDto.builder()
                .paramKey("PAR-01")
                .name("XP base")
                .parameterType("COURSE")
                .build();

        when(parameterDefinitionService.getAllDefinitions()).thenReturn(List.of(dto));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/definitions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].param_key").value("PAR-01"))
                .andExpect(jsonPath("$[0].name").value("XP base"));
    }

    @Test
    @DisplayName("GET /api/administration/parameters/definitions/{key} should return 200 when found")
    void getDefinitionByKey_existingKey_returnsOk() throws Exception {
        // GIVEN
        ParameterDefinitionResponseDto dto = ParameterDefinitionResponseDto.builder()
                .paramKey("PAR-12")
                .name("Vidas")
                .parameterType("COURSE")
                .build();

        when(parameterDefinitionService.getDefinitionByKey("PAR-12")).thenReturn(dto);

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/definitions/PAR-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.param_key").value("PAR-12"))
                .andExpect(jsonPath("$.name").value("Vidas"));
    }

    @Test
    @DisplayName("GET /api/administration/parameters/definitions/{key} should return 404 when missing")
    void getDefinitionByKey_missingKey_returnsNotFound() throws Exception {
        // GIVEN
        when(parameterDefinitionService.getDefinitionByKey("PAR-99"))
                .thenThrow(new ParameterNotFoundException("PAR-99"));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/definitions/PAR-99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Parameter not found with key: PAR-99"));
    }
}
