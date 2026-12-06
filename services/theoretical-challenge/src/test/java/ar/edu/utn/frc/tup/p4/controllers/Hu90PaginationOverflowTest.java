package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU90 - CA3 (H-06): una pagina tan alta que el offset ({@code page * size}) no entra en un
 * {@code int} da 400 en {@code page}, no 500.
 *
 * <p>Antes de la correccion, Spring Data JPA rechazaba el offset con
 * {@code InvalidDataAccessApiUsageException} ("Page offset exceeds Integer.MAX_VALUE"), que no
 * tiene handler propio y caia en el generico de {@link ApiExceptionHandler}.</p>
 */
@SpringBootTest
class Hu90PaginationOverflowTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "/api/theoretical-challenge/contents, PROFESSOR",
            "/api/theoretical-challenge/admin/anonymizations, ADMIN",
            "/api/theoretical-challenge/items, PROFESSOR",
            "/api/theoretical-challenge/items/marketplace, PROFESSOR"
    })
    @DisplayName("HU90-CA3 (H-06) - Una pagina que desborda el offset da 400 en page, no 500")
    void hu90Ca3AnOverflowingPageIsRejected(final String path, final String role) throws Exception {
        mvc.perform(get(path)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "00000000-0000-0000-0000-000000000090")
                        .header(IdentityHeaders.USER_ROLES, role)
                        .param("page", String.valueOf(Integer.MAX_VALUE)).param("size", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("page: la pagina pedida esta fuera de rango"));
    }
}
