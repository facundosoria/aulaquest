package ar.edu.utn.frc.tup.p4.administration.controllers.audit;

import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.UsersAuditPdfRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.services.UsersAuditPdfService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP contract of the users and access history PDF; the content is covered by the service. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("POST /audit/users/export")
class UsersAuditExportControllerTest {

    /** Endpoint under test. */
    private static final String URL = "/api/backoffice/audit/users/export";

    /** Bytes the service answers. */
    private static final byte[] BYTES = {1, 2, 3};

    /** Prints the history. */
    @Mock
    private UsersAuditPdfService service;

    /** HTTP client of the controller. */
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(new UsersAuditExportController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @Test
    @DisplayName("A valid body downloads the PDF, never cached, with the snake_case fields read")
    void export_validBody_downloadsPdf() throws Exception {
        // GIVEN
        when(service.export(any())).thenReturn(ExportDownloadDto.builder()
                .fileName("auditoria_usuarios_accesos_20261117_154500.pdf")
                .contentType("application/pdf").content(BYTES).build());
        String body = """
                {"language":"es","period":"Últimos 7 días","rows":[{"changed_at":"17/11/26 12:25",
                "actor":"Ana","action":"Creación","kind":"Cuentas","subject":"Ana","changes":"Estado: Activo"}]}
                """;

        // WHEN / THEN
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"auditoria_usuarios_accesos_20261117_154500.pdf\""))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/pdf"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().bytes(BYTES));
        ArgumentCaptor<UsersAuditPdfRequestDto> request = ArgumentCaptor.forClass(UsersAuditPdfRequestDto.class);
        verify(service).export(request.capture());
        assertThat(request.getValue().getRows().getFirst().getChangedAt()).isEqualTo("17/11/26 12:25");
    }

    @Test
    @DisplayName("A body without rows returns a 400 ProblemDetail and prints nothing")
    void export_withoutRows_returnsBadRequestProblemDetail() throws Exception {
        // GIVEN
        String body = "{\"period\":\"Hoy\"}";

        // WHEN
        ResultActions result = mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("rows"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("More rows than the screen exports is a 400 and prints nothing")
    void export_tooManyRows_isBadRequest() throws Exception {
        // GIVEN
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i <= UsersAuditPdfRequestDto.MAX_ROWS; i++) {
            rows.append(i == 0 ? "" : ",").append("{\"actor\":\"A\"}");
        }

        // WHEN / THEN
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"rows\":[" + rows + "]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
