package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.services.BadgeCatalogService;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Insignias por curso: el profesor apaga una insignia del sistema en su curso y la vuelve a activar.
 * Apagada deja de otorgarse y de verse entre las pendientes; las otras cohortes no se enteran.
 */
@SpringBootTest
class BadgeHiddenTest {

    private static final String API = "/api/roadmap";

    /** Explorador (V17): una de las 8 insignias fijas del sistema. */
    private static final String SYSTEM_BADGE = "b0d6e000-0000-4000-8000-000000000006";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private BadgeRepository badges;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoSpyBean
    private BadgeCatalogService catalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID owner = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(owner, course)).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
    }

    /** El catálogo marca cada insignia como apagada o no, y apagar es idempotente. */
    @Test
    void ownerHidesAndRestoresASystemBadge() throws Exception {
        assertFalse(isHiddenInCatalog(SYSTEM_BADGE));

        hide(SYSTEM_BADGE, true).andExpect(status().isOk()).andExpect(jsonPath("$.data.hidden").value(true));
        hide(SYSTEM_BADGE, true).andExpect(status().isOk());
        assertTrue(isHiddenInCatalog(SYSTEM_BADGE));

        hide(SYSTEM_BADGE, false).andExpect(status().isOk()).andExpect(jsonPath("$.data.hidden").value(false));
        hide(SYSTEM_BADGE, false).andExpect(status().isOk());
        assertFalse(isHiddenInCatalog(SYSTEM_BADGE));
    }

    /** Dos pedidos a la vez: el que choca con la restricción única la encuentra apagada y responde 200. */
    @Test
    void aRacedHideCountsAsAlreadyHidden() throws Exception {
        UUID id = UUID.fromString(SYSTEM_BADGE);
        doThrow(new DataIntegrityViolationException("uq_course_badge_exclusion"))
                .doCallRealMethod().when(catalog).changeVisibility(course, id, true);

        hide(SYSTEM_BADGE, true).andExpect(status().isOk()).andExpect(jsonPath("$.data.hidden").value(true));

        verify(catalog, times(2)).changeVisibility(course, id, true);
        hide(SYSTEM_BADGE, false).andExpect(status().isOk());
    }

    /** Apagada, ya no está entre las que la cohorte otorga y muestra; las otras cohortes la conservan. */
    @Test
    void hiddenBadgeLeavesTheActiveOnesOfThatCourseOnly() throws Exception {
        UUID otherCourse = UUID.randomUUID();
        UUID id = UUID.fromString(SYSTEM_BADGE);
        assertTrue(activeIds(course).contains(id));

        hide(SYSTEM_BADGE, true).andExpect(status().isOk());

        assertFalse(activeIds(course).contains(id));
        assertTrue(activeIds(otherCourse).contains(id));
        hide(SYSTEM_BADGE, false).andExpect(status().isOk());
        assertTrue(activeIds(course).contains(id));
    }

    /** Una insignia del profesor no se apaga, se da de baja (400); una inexistente es 404. */
    @Test
    void onlySystemBadgesCanBeHidden() throws Exception {
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Propia\",\"type\":\"CROSS_CUTTING\",\"criterion\":\"MIN_XP\","
                                + "\"criterion_value\":100,\"icon_code\":\"GENERIC_STAR\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String own = JsonPath.read(created, "$.data.id");

        hide(own, true).andExpect(status().isBadRequest());
        hide(UUID.randomUUID().toString(), true).andExpect(status().isNotFound());
    }

    /** Un profesor ajeno no puede apagar nada en el curso. */
    @Test
    void foreignProfessorCannotHide() throws Exception {
        mvc.perform(put(url() + "/" + SYSTEM_BADGE + "/hidden").with(actingAs(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"hidden\":true}"))
                .andExpect(status().isForbidden());
        assertFalse(isHiddenInCatalog(SYSTEM_BADGE));
    }

    /** El cuerpo sin {@code hidden} es inválido (400). */
    @Test
    void missingFlagIsRejected() throws Exception {
        mvc.perform(put(url() + "/" + SYSTEM_BADGE + "/hidden").with(actingAs(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    private org.springframework.test.web.servlet.ResultActions hide(String badgeId, boolean hidden)
            throws Exception {
        return mvc.perform(put(url() + "/" + badgeId + "/hidden").with(actingAs(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"hidden\":" + hidden + "}"));
    }

    private boolean isHiddenInCatalog(String badgeId) throws Exception {
        String list = mvc.perform(get(url()).with(actingAs(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Boolean> flags = JsonPath.read(list, "$.data[?(@.id=='" + badgeId + "')].hidden");
        assertEquals(1, flags.size());
        return flags.get(0);
    }

    private List<UUID> activeIds(UUID cohort) {
        return badges.findActiveForOrganization(TestOrganization.ID, cohort).stream().map(BadgeEntity::getId).toList();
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
