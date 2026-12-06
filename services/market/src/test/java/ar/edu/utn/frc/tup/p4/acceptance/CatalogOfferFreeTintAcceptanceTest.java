package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Free item colour end to end over HTTP: a professor publishes an offer with a
 * {@code #rrggbb} icon colour, it is stored as sent and the student storefront
 * shows it; a malformed colour is rejected naming the accepted pattern.
 */
@SpringBootTest
@Transactional
@Tag("integration")
@DisplayName("Color libre del ícono: publicar una oferta con #rrggbb y verla en la vitrina")
class CatalogOfferFreeTintAcceptanceTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String PROFESSOR_ID = TestUsers.id("201");
    private static final String STUDENT_ID = TestUsers.id("usr-student-001");
    private static final String MANAGE_URL = "/api/market/courses/{courseId}/catalog/manage";
    private static final String STOREFRONT_URL = "/api/market/courses/{courseId}/catalog";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("Un color #rrggbb se guarda tal cual y el alumno lo ve en la vitrina")
    void freeTint_should_beStoredAndShownInTheStorefront() throws Exception {
        String body = mockMvc.perform(as(post(MANAGE_URL, COURSE_ID), PROFESSOR_ID, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(offerJson("#e03131")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.icon_variant", is("#e03131")))
                .andExpect(jsonPath("$.icon_shape", is(2)))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(as(get(STOREFRONT_URL, COURSE_ID), STUDENT_ID, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].icon_variant", hasItem("#e03131")));
        assertThat(body).contains("Escudo rojo");
    }

    @Test
    @DisplayName("Un color mal escrito se rechaza nombrando el formato aceptado")
    void malformedTint_should_beRejectedNamingThePattern() throws Exception {
        mockMvc.perform(as(post(MANAGE_URL, COURSE_ID), PROFESSOR_ID, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(offerJson("#E03131")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("icon_variant")))
                .andExpect(jsonPath("$.errors[0].params.pattern", is("#rrggbb")));
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String userId,
            String role) {
        return request
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, role);
    }

    private static String offerJson(String colour) {
        return """
                {"template_id":"tpl-shield-base","item_type":"SHIELD","custom_name":"Escudo rojo",
                 "coin_price":100,"icon_shape":2,"icon_variant":"%s",
                 "configuration":{"charges":1,"applicable_challenges":"ALL","usable_in_exams":true}}
                """.formatted(colour);
    }
}
