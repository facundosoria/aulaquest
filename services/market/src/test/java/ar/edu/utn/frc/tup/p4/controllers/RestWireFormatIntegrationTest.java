package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pins the REST wire format against the real application context: success bodies are
 * snake_case and so are error bodies (explicit {@code @JsonProperty} names, e.g.
 * {@code request_id}; there is no global Jackson naming strategy).
 */
@SpringBootTest
@Transactional
@Tag("integration")
@DisplayName("REST wire format: snake_case success and error bodies")
class RestWireFormatIntegrationTest {

    private static final String TEMPLATES_URL = "/api/market/templates";
    private static final String NAMING_PROPERTY = "spring.jackson.property-naming-strategy";

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("Un cuerpo de éxito se serializa en snake_case con el mapper real de la aplicación")
    void successBodyShouldBeSnakeCase() throws Exception {
        listTemplatesAs("PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].template_id").exists())
                .andExpect(jsonPath("$[0].default_coin_price").exists())
                .andExpect(jsonPath("$[0].templateId").doesNotExist())
                .andExpect(jsonPath("$[0].defaultCoinPrice").doesNotExist());
    }

    @Test
    @DisplayName("Un cuerpo de error se serializa en snake_case (request_id) como el resto de los cuerpos")
    void errorBodyShouldBeSnakeCase() throws Exception {
        listTemplatesAs("STUDENT")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.request_id").value("req-wire-1"))
                .andExpect(jsonPath("$.requestId").doesNotExist());
    }

    @Test
    @DisplayName("ErrorApi serializa request_id en snake_case y FieldErrorApi mantiene field y message")
    void errorDtosShouldSerializeSnakeCase() {
        ErrorApi error = ErrorApi.builder()
                .requestId("req-1")
                .errors(List.of(new FieldErrorApi("configuration.charges", "must be greater than 0")))
                .build();

        String json = RestWire.converter().getMapper().writeValueAsString(error);

        assertThat(json).contains("\"request_id\":\"req-1\"").doesNotContain("requestId");
        assertThat(json).contains("\"field\":\"configuration.charges\"", "\"message\":\"must be greater than 0\"",
                "\"code\":\"VALIDATION_INVALID_VALUE\"", "\"params\":{}");
    }

    @Test
    @DisplayName("Ningun application.properties declara una estrategia global de nombres Jackson")
    void noApplicationPropertiesShouldDeclareAGlobalNamingStrategy() throws IOException {
        for (String file : List.of("src/main/resources/application.properties",
                "src/test/resources/application.properties")) {
            Properties properties = new Properties();
            try (Reader reader = Files.newBufferedReader(Path.of(file))) {
                properties.load(reader);
            }

            assertThat(properties.getProperty(NAMING_PROPERTY)).as(file).isNull();
        }
    }

    @Test
    @DisplayName("Un cuerpo Map usa claves snake_case")
    void mapBodyShouldUseSnakeCaseKeys() throws Exception {
        mockMvc.perform(get("/api/market/whoami")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("usr-001"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("market-service"))
                .andExpect(jsonPath("$.received_headers").exists())
                .andExpect(jsonPath("$.receivedHeaders").doesNotExist());
    }

    private ResultActions listTemplatesAs(String role) throws Exception {
        return mockMvc.perform(get(TEMPLATES_URL)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("usr-001"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.REQUEST_ID, "req-wire-1"));
    }
}
