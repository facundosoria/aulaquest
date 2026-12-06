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

import com.jayway.jsonpath.JsonPath;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Insignias por curso: el profesor pinta el ícono de su insignia con un metal. Es opcional, se
 * puede cambiar o quitar, y solo se aceptan los metales de la lista cerrada.
 */
@SpringBootTest
class BadgeIconTierTest {

    private static final String API = "/api/roadmap";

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
        RoadmapTestSupport.allowTestOrganization(ownership);
    }

    /** Sin metal la insignia conserva los colores del ícono: el campo viaja como null. */
    @Test
    void withoutTierTheIconKeepsItsColors() throws Exception {
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Sin metal", 100, "")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.icon_tier").doesNotExist());
    }

    /** El metal que se manda es el que se devuelve, en el alta y en el catálogo. */
    @Test
    void theChosenTierIsSavedAndListed() throws Exception {
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Con oro", 200, ",\"icon_tier\":\"GOLD\"")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.icon_tier").value("GOLD"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        String list = mvc.perform(get(url()).with(actingAs(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        java.util.List<String> tiers = JsonPath.read(list, "$.data[?(@.id=='" + id + "')].icon_tier");
        assertEquals(java.util.List.of("GOLD"), tiers);
    }

    /** Editar cambia el metal y volver a mandarlo vacío lo quita. */
    @Test
    void theTierCanBeChangedAndRemoved() throws Exception {
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Cambiante", 300, ",\"icon_tier\":\"BRONZE\"")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        mvc.perform(put(url() + "/" + id).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Cambiante", 300, ",\"icon_tier\":\"RUBY\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.icon_tier").value("RUBY"));

        mvc.perform(put(url() + "/" + id).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Cambiante", 300, "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.icon_tier").doesNotExist());
    }

    /** Un metal fuera de la lista no se acepta. */
    @Test
    void anUnknownTierIsRejected() throws Exception {
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Metal raro", 400, ",\"icon_tier\":\"COPPER\"")))
                .andExpect(status().isBadRequest());
    }

    /** Los seis metales de la lista se aceptan. */
    @Test
    void everyTierOfTheListIsAccepted() throws Exception {
        int value = 1000;
        for (String tier : new String[] {"BRONZE", "SILVER", "GOLD", "PLATINUM", "EMERALD", "RUBY"}) {
            mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                            .content(body("Metal " + tier, value++, ",\"icon_tier\":\"" + tier + "\"")))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.icon_tier").value(tier));
        }
    }

    private String url() {
        return API + "/courses/" + course + "/badges";
    }

    private static String body(String name, int xp, String extra) {
        return "{\"name\":\"" + name + "\",\"description\":\"d\",\"type\":\"CROSS_CUTTING\","
                + "\"criterion\":\"MIN_XP\",\"criterion_value\":" + xp + ",\"icon_code\":\"GENERIC_STAR\""
                + extra + "}";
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
