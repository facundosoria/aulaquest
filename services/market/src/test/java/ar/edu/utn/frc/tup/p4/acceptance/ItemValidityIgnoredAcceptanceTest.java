package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * US-5225 T04 (Task #5229): the item validity field was discarded, but the frontend may keep
 * sending it for a while. Against the real application context, publishing with the field in the
 * body, in either spelling, must be accepted and the field must never come back in the response.
 */
@SpringBootTest
@Transactional
@Tag("integration")
@DisplayName("US-5225 T04: publicar con itemValidityDays se acepta y el campo se ignora")
class ItemValidityIgnoredAcceptanceTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    /**
     * Course catalog management route.
     */
    private static final String MANAGE_URL = "/api/market/courses/{courseId}/catalog/manage";

    /**
     * Course the mock instructor client assigns to {@link #PROFESSOR_ID}.
     */
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    /**
     * Professor authorized for {@link #COURSE_ID} by the mock instructor client.
     */
    private static final String PROFESSOR_ID = TestUsers.id("201");

    /**
     * Wire name of the discarded field, snake_case (the official REST format).
     */
    private static final String SNAKE_FIELD = "item_validity_days";

    /**
     * Name of the discarded field in camelCase. The frontend does not send it this way (its case
     * converter interceptor writes snake_case); it is an unrecognized key used as a defensive case.
     */
    private static final String CAMEL_FIELD = "itemValidityDays";

    /**
     * Spring web application context.
     */
    @Autowired
    private WebApplicationContext webApplicationContext;

    /**
     * MockMvc over the real context with Spring Security applied.
     */
    private MockMvc mockMvc;

    /**
     * Builds MockMvc over the full application context.
     */
    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("SHIELD con item_validity_days (snake_case): 201 y la respuesta no trae el campo")
    void shieldWithSnakeCaseFieldIsAcceptedAndIgnored() throws Exception {
        assertCreatedWithoutField(shieldBody(SNAKE_FIELD));
    }

    @Test
    @DisplayName("SHIELD con itemValidityDays (clave camelCase no reconocida, caso defensivo): 201 y la respuesta no trae el campo")
    void shieldWithCamelCaseFieldIsAcceptedAndIgnored() throws Exception {
        assertCreatedWithoutField(shieldBody(CAMEL_FIELD));
    }

    @Test
    @DisplayName("LIFE con item_validity_days (snake_case): 201 en lugar de 400, y la respuesta no trae el campo")
    void lifeWithSnakeCaseFieldIsAcceptedAndIgnored() throws Exception {
        assertCreatedWithoutField(lifeBody(SNAKE_FIELD));
    }

    @Test
    @DisplayName("LIFE con itemValidityDays (clave camelCase no reconocida, caso defensivo): 201 y la respuesta no trae el campo")
    void lifeWithCamelCaseFieldIsAcceptedAndIgnored() throws Exception {
        assertCreatedWithoutField(lifeBody(CAMEL_FIELD));
    }

    /**
     * Publishes the body and checks the offer is created and the response does not mention the
     * discarded field in any spelling, not even as a null value.
     *
     * @param body raw request JSON
     * @throws Exception on MockMvc failure
     */
    private void assertCreatedWithoutField(String body) throws Exception {
        MvcResult result = mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .doesNotContain(SNAKE_FIELD)
                .doesNotContain(CAMEL_FIELD);
    }

    /**
     * Raw SHIELD publish request carrying the discarded field.
     *
     * @param fieldName spelling of the discarded field
     * @return request JSON
     */
    private static String shieldBody(String fieldName) {
        return """
                {"template_id":"tpl-shield-base","item_type":"SHIELD","custom_name":"Escudo sin vencimiento",
                 "coin_price":250,"total_stock":10,
                 "configuration":{"charges":2,"applicable_challenges":"ALL","usable_in_exams":true},
                 "%s":15}
                """.formatted(fieldName);
    }

    /**
     * Raw LIFE publish request carrying the discarded field.
     *
     * @param fieldName spelling of the discarded field
     * @return request JSON
     */
    private static String lifeBody(String fieldName) {
        return """
                {"template_id":"tpl-life-potion","item_type":"LIFE","custom_name":"Vida sin vencimiento",
                 "coin_price":500,"total_stock":10,
                 "configuration":{"lives_granted":1},
                 "%s":15}
                """.formatted(fieldName);
    }
}
