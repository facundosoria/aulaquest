package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OpenAPI/Swagger solo en dev (normativa de la catedra). The prod profile turns it off with
 * two properties; this test pins them in application-prod and checks that, with them,
 * neither the contract nor the UI is served to anyone.
 */
@SpringBootTest(properties = {"springdoc.api-docs.enabled=false", "springdoc.swagger-ui.enabled=false"})
class SwaggerOffInProdTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void theProdProfileTurnsOffTheContractAndTheUi() throws IOException {
        // The real file, not the classpath: src/test/resources would shadow it.
        Properties prod = new Properties();
        Path path = Path.of("src", "main", "resources", "application-prod.properties");
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            prod.load(reader);
        }

        assertEquals("false", prod.getProperty("springdoc.api-docs.enabled"));
        assertEquals("false", prod.getProperty("springdoc.swagger-ui.enabled"));
    }

    @Test
    void withThosePropertiesNeitherTheContractNorTheUiIsServed() throws Exception {
        for (String path : new String[] {"/v3/api-docs", "/swagger-ui.html", "/swagger-ui/index.html"}) {
            mvc.perform(get(path)
                            .header("X-Principal-Type", "user")
                            .header("X-User-Id", "00000000-0000-4000-8000-0000000000ad")
                            .header("X-User-Roles", "ADMIN"))
                    .andExpect(status().isNotFound());
        }
    }
}
