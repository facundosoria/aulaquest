package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.models.Biome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bioma visual de la sección (RF-CUR-04): columna {@code biome}, catálogo cerrado
 * ({@link com.utn.tpi.roadmap.models.Biome}), guardado por POST/PUT/PATCH y devuelto en el grafo.
 * Null = pradera en el front.
 */
@SpringBootTest
class SectionBiomeTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Test
    void createsASectionWithABiomeFromTheCatalog() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(section("Unidad", 1, "SPACE")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertEquals("SPACE", JsonPath.read(body, "$.data.biome"));
    }

    @ParameterizedTest
    @EnumSource(Biome.class)
    void createsASectionWithEveryBiomeOfTheCatalog(Biome biome) throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(section("Mundo", 1, biome.name())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertEquals(biome.name(), JsonPath.read(body, "$.data.biome"));
    }

    @Test
    void withoutABiomeTheSectionHasNoneChosen() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(section("Unidad", 1, null)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertNull(JsonPath.read(body, "$.data.biome"));
    }

    @Test
    void rejectsABiomeOutsideTheCatalog() throws Exception {
        mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(section("Unidad", 1, "MARS")))
                .andExpect(status().isBadRequest());
    }

    /** Lo que lee el front para dibujar el mapa de cada sección. */
    @Test
    void theRoadmapGraphIncludesTheBiomeOfEachSection() throws Exception {
        createSection(section("Luna", 1, "SPACE"));
        createSection(section("Pradera", 2, null));

        mvc.perform(get(API + "/courses/" + course).with(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].biome").value("SPACE"))
                .andExpect(jsonPath("$.data.sections[1].biome").doesNotExist());
    }

    @Test
    void patchingOnlyTheBiomeKeepsTheNameAndPosition() throws Exception {
        String sectionId = createSection(section("Unidad", 1, "DESERT"));

        mvc.perform(patch(API + "/sections/" + sectionId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"biome\":\"LAVA\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.biome").value("LAVA"))
                .andExpect(jsonPath("$.data.name").value("Unidad"))
                .andExpect(jsonPath("$.data.sort_order").value(1));
    }

    @Test
    void patchingWithoutABiomeKeepsTheOneChosen() throws Exception {
        String sectionId = createSection(section("Unidad", 1, "SNOW"));

        mvc.perform(patch(API + "/sections/" + sectionId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Unidad renombrada\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Unidad renombrada"))
                .andExpect(jsonPath("$.data.biome").value("SNOW"));
    }

    @Test
    void patchingWithABiomeOutsideTheCatalogIsRejected() throws Exception {
        String sectionId = createSection(section("Unidad", 1, "SNOW"));

        mvc.perform(patch(API + "/sections/" + sectionId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"biome\":\"MARS\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void puttingWithABiomeReplacesIt() throws Exception {
        String sectionId = createSection(section("Unidad", 1, "MEADOW"));

        mvc.perform(put(API + "/sections/" + sectionId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(section("Unidad", 1, "SPACE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.biome").value("SPACE"));
    }

    /** PUT es reemplazo completo (igual que el ícono del nodo): el front manda siempre el bioma. */
    @Test
    void puttingWithoutABiomeLeavesTheSectionWithNone() throws Exception {
        String sectionId = createSection(section("Unidad", 1, "LAVA"));

        mvc.perform(put(API + "/sections/" + sectionId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(section("Unidad", 1, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.biome").doesNotExist());
    }

    private String createSection(String json) throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private static String section(String name, int sortOrder, String biome) {
        String value = biome == null ? "null" : "\"" + biome + "\"";
        return "{\"name\":\"" + name + "\",\"sort_order\":" + sortOrder + ",\"biome\":" + value + "}";
    }

    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
