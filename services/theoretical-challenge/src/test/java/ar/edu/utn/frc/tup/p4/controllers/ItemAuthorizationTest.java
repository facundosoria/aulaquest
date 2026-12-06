package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.function.Supplier;
import java.util.stream.Stream;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU18 CA3: cada endpoint del banco tiene su test de acceso denegado, no solo el del dueno.
 * Un alumno y un microservicio reciben 403, y sin identidad es 401. El servicio nunca se llama.
 */
@SpringBootTest
class ItemAuthorizationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String ITEMS = "/api/theoretical-challenge/items";

    private static final String BODY = "{\"statement\":\"x\",\"type\":\"TRUE_FALSE\",\"payload\":{},"
            + "\"criterion\":{\"correct_value\":true}}";

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private ItemService itemService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
    }

    static Stream<Supplier<MockHttpServletRequestBuilder>> endpoints() {
        return Stream.of(
                () -> post(ITEMS).contentType(MediaType.APPLICATION_JSON).content(BODY),
                () -> put(ITEMS + "/1").contentType(MediaType.APPLICATION_JSON).content(BODY),
                () -> get(ITEMS + "/1"),
                () -> get(ITEMS),
                () -> delete(ITEMS + "/1"));
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    @DisplayName("Un alumno recibe 403 en el banco")
    void aStudentIsForbidden(final Supplier<MockHttpServletRequestBuilder> endpoint) throws Exception {
        mvc.perform(endpoint.get()
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(itemService);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    @DisplayName("Un microservicio recibe 403 en el banco, aunque traiga scopes")
    void aServiceIsForbidden(final Supplier<MockHttpServletRequestBuilder> endpoint) throws Exception {
        mvc.perform(endpoint.get()
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "engine-challenge-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,theoretical-challenge.correction.request"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(itemService);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    @DisplayName("Sin identidad del gateway es 401")
    void withoutIdentityIsUnauthorized(final Supplier<MockHttpServletRequestBuilder> endpoint) throws Exception {
        mvc.perform(endpoint.get()).andExpect(status().isUnauthorized());
        verifyNoInteractions(itemService);
    }
}
