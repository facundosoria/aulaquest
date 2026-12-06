package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Con el modo multi-organización activo, un curso que Courses no expone a la organización del
 * pedido responde el mismo 404 que uno que no existe, también en las rutas de apagar y de
 * estadísticas de las insignias. Un 403 confirmaría que el curso existe en otra institución.
 */
@SpringBootTest
class BadgeOrganizationIsolationTest {

    private static final String API = "/api/roadmap";

    /** Explorador (V17): una de las 8 insignias fijas del sistema. */
    private static final String SYSTEM_BADGE = "b0d6e000-0000-4000-8000-000000000006";

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID owner = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(owner, course)).thenReturn(true);
    }

    @Test
    void hidingInACourseOfAnotherOrganizationIsNotFound() throws Exception {
        when(ownership.isInOrganization(course, TestOrganization.ID)).thenReturn(false);

        mvc.perform(hide()).andExpect(status().isNotFound());
    }

    @Test
    void theStatsOfACourseOfAnotherOrganizationAreNotFound() throws Exception {
        when(ownership.isInOrganization(course, TestOrganization.ID)).thenReturn(false);

        mvc.perform(get(url() + "/stats").with(actingAs(owner))).andExpect(status().isNotFound());
    }

    /** Control: con el curso visible en la organización, las mismas rutas responden bien. */
    @Test
    void theSameRoutesWorkWhenTheCourseIsVisible() throws Exception {
        when(ownership.isInOrganization(course, TestOrganization.ID)).thenReturn(true);

        mvc.perform(hide()).andExpect(status().isOk());
        mvc.perform(get(url() + "/stats").with(actingAs(owner))).andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.RequestBuilder hide() {
        return put(url() + "/" + SYSTEM_BADGE + "/hidden").with(actingAs(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"hidden\":true}");
    }

    private String url() {
        return API + "/courses/" + course + "/badges";
    }

    private static RequestPostProcessor actingAs(UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            return request;
        };
    }
}
