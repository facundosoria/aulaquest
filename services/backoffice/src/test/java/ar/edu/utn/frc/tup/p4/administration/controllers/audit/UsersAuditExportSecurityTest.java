package ar.edu.utn.frc.tup.p4.administration.controllers.audit;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.UsersAuditPdfRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.services.UsersAuditPdfService;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Who may print the users and access history. Requests go through the real
 * Gateway filter and SecurityConfig, so each annotation of the endpoint
 * (permission, persons only) is exercised; the PDF service is mocked at the
 * boundary of the controller.
 */
@Tag("integration")
@DisplayName("Users audit export security")
@RequiredArgsConstructor
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@SpringBootTest(properties = {
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public"})
class UsersAuditExportSecurityTest {

    /** Smallest valid body: one row. */
    private static final String BODY = "{\"language\":\"es\",\"rows\":[{\"changed_at\":\"27/10/2026 12:00\","
            + "\"actor\":\"Ana Pérez\",\"action\":\"Actualización de rol\",\"kind\":\"Cuentas\","
            + "\"subject\":\"Beto Gómez\",\"changes\":\"Rol\"}]}";

    /** Organization of the administrator. */
    private static final String ORGANIZATION = "74835f35-da31-47a0-afff-607eea7e6ec1";

    /** Real MVC and security application context. */
    private final WebApplicationContext webApplicationContext;

    /** Application properties used to resolve the route. */
    private final Environment environment;

    /** PDF printer behind the controller, mocked at its boundary. */
    @MockitoBean
    private UsersAuditPdfService usersAuditPdfService;

    /** Request client configured with the real security chain. */
    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    /** The export path, following app.api.private-path. */
    private String exportPath() {
        RequestMapping mapping = UsersAuditExportController.class.getAnnotation(RequestMapping.class);
        return environment.resolveRequiredPlaceholders(mapping.value()[0]) + "/export";
    }

    private MockHttpServletRequestBuilder exportAs(String role) {
        return post(exportPath())
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", role)
                .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION);
    }

    @Test
    @DisplayName("An ADMIN of the organization gets the PDF")
    void export_asAdmin_returnsThePdf() throws Exception {
        // GIVEN
        when(usersAuditPdfService.export(any(UsersAuditPdfRequestDto.class))).thenReturn(ExportDownloadDto.builder()
                .fileName("auditoria_usuarios_accesos.pdf").contentType("application/pdf")
                .content(new byte[] {'%', 'P', 'D', 'F'}).build());

        // WHEN
        ResultActions result = mockMvc.perform(exportAs("ADMIN"));

        // THEN
        result.andExpect(status().isOk());
    }

    @ParameterizedTest(name = "POST users audit export as {0} is rejected with 403")
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "GESTOR"})
    @DisplayName("A person without backoffice.audit.read gets 403 and nothing is printed")
    void export_asPersonWithoutThePermission_returns403(String role) throws Exception {
        // GIVEN / WHEN
        ResultActions result = mockMvc.perform(exportAs(role));

        // THEN
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        verifyNoInteractions(usersAuditPdfService);
    }

    @Test
    @DisplayName("A microservice gets 403: the history is printed for a person")
    void export_asService_returns403() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = post(exportPath())
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY)
                .header("X-Principal-Type", "service")
                .header("X-Service-Id", "users-service")
                .header("X-Service-Scopes", "MS,READ_PARAMS");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        verifyNoInteractions(usersAuditPdfService);
    }

    @Test
    @DisplayName("Without the identity of the Gateway the request gets 401")
    void export_withoutHeaders_returns401() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = post(exportPath())
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY);

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        verifyNoInteractions(usersAuditPdfService);
    }
}
