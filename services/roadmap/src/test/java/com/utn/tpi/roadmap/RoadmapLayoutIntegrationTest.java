package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.layout.RoadmapLayoutRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contrato HTTP del layout contra Flyway y la base H2. */
@SpringBootTest
class RoadmapLayoutIntegrationTest {
    @Autowired private WebApplicationContext context;
    @Autowired private RoadmapRepository roadmaps;
    @Autowired private SectionRepository sections;
    @Autowired private RoadmapLayoutRepository layouts;
    @Autowired private JdbcTemplate jdbc;
    private final UUID admin = UUID.randomUUID();
    private MockMvc mvc;
    private String path;
    private UUID regionId;
    private UUID roadmapId;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(UUID.randomUUID());
        roadmap.setOrganizationId(TestOrganization.ID);
        roadmap.setPrimary(true);
        roadmap = roadmaps.saveAndFlush(roadmap);
        roadmapId = roadmap.getId();
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad");
        section.setSortOrder(1);
        regionId = sections.saveAndFlush(section).getId();
        path = "/api/roadmap/roadmaps/" + roadmap.getId() + "/layout";
    }

    @AfterEach
    void tearDown() {
        if (roadmapId != null) {
            jdbc.update("DELETE FROM roadmap_layout WHERE roadmap_id = ?", roadmapId);
            jdbc.update("DELETE FROM section WHERE roadmap_id = ?", roadmapId);
            jdbc.update("DELETE FROM graph_sync_pending WHERE roadmap_id = ?", roadmapId);
            jdbc.update("DELETE FROM roadmap WHERE id = ?", roadmapId);
        }
    }

    @Test
    void savesChecksPreconditionsAndResetsWithoutReusingTags() throws Exception {
        MvcResult initial = mvc.perform(get(path).with(actor("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.edges").isEmpty()).andReturn();
        String original = initial.getResponse().getHeader("ETag");
        String doc = "{\"regions\":[{\"regionId\":\"" + regionId
                + "\",\"offsetX\":120,\"offsetY\":-40}],\"edges\":[]}";
        mvc.perform(put(path).with(actor("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(doc))
                .andExpect(status().isPreconditionRequired());
        mvc.perform(put(path).with(actor("ADMIN")).header("If-Match", original)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"regions\":[{\"regionId\":\"not-a-uuid\",\"offsetX\":1,\"offsetY\":2}],\"edges\":[]}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ROADMAP_LAYOUT_INVALID"));
        mvc.perform(put(path).with(actor("ADMIN")).header("If-Match", original)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"regions\":["))
                .andExpect(status().isBadRequest());
        MvcResult saved = mvc.perform(put(path).with(actor("ADMIN")).header("If-Match", original)
                        .contentType(MediaType.APPLICATION_JSON).content(doc))
                .andExpect(status().isOk()).andExpect(jsonPath("$.regions[0].offset_x").value(120)).andReturn();
        String changed = saved.getResponse().getHeader("ETag");
        assertThat(changed).isNotEqualTo(original);
        mvc.perform(put(path).with(actor("ADMIN")).header("If-Match", original)
                        .contentType(MediaType.APPLICATION_JSON).content(doc))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(delete(path).with(actor("STUDENT")).header("If-Match", changed))
                .andExpect(status().isForbidden());
        mvc.perform(delete(path).with(actor("ADMIN")).header("If-Match", changed))
                .andExpect(status().isNoContent());
        MvcResult reset = mvc.perform(get(path).with(actor("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.regions").isEmpty()).andReturn();
        assertThat(reset.getResponse().getHeader("ETag")).isNotEqualTo(original).isNotEqualTo(changed);
    }

    @Test
    void onlyOneConcurrentWriterCanUseTheSameEtag() throws Exception {
        String tag = mvc.perform(get(path).with(actor("ADMIN"))).andExpect(status().isOk())
                .andReturn().getResponse().getHeader("ETag");
        String body = "{\"regions\":[{\"regionId\":\"" + regionId
                + "\",\"offsetX\":10,\"offsetY\":20}],\"edges\":[]}";
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                return mvc.perform(put(path).with(actor("ADMIN")).header("If-Match", tag)
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                start.await();
                return mvc.perform(put(path).with(actor("ADMIN")).header("If-Match", tag)
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(java.util.List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 412);
        }
    }

    @Test
    void anotherOrganizationCannotReadOrWriteTheLayout() throws Exception {
        UUID anotherOrg = UUID.randomUUID();
        mvc.perform(get(path).with(actor("ADMIN", anotherOrg))).andExpect(status().isNotFound());
        mvc.perform(put(path).with(actor("ADMIN", anotherOrg)).header("If-Match", "\"anything\"")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"regions\":[],\"edges\":[]}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void supportsWeakAndCommaSeparatedIfMatchTagsAndRejectsWildcard() throws Exception {
        MvcResult initial = mvc.perform(get(path).with(actor("ADMIN")))
                .andExpect(status().isOk()).andReturn();
        String tag = initial.getResponse().getHeader("ETag");
        String doc = "{\"regions\":[{\"region_id\":\"" + regionId
                + "\",\"offset_x\":10,\"offset_y\":20}],\"edges\":[]}";
        MvcResult r1 = mvc.perform(put(path).with(actor("ADMIN")).header("If-Match", "W/" + tag)
                        .contentType(MediaType.APPLICATION_JSON).content(doc))
                .andExpect(status().isOk()).andReturn();
        String tag1 = r1.getResponse().getHeader("ETag");
        mvc.perform(put(path).with(actor("ADMIN")).header("If-Match", "\"old-tag\", " + tag1)
                        .contentType(MediaType.APPLICATION_JSON).content(doc))
                .andExpect(status().isOk());
        mvc.perform(put(path).with(actor("ADMIN")).header("If-Match", "*")
                        .contentType(MediaType.APPLICATION_JSON).content(doc))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("ROADMAP_LAYOUT_PRECONDITION_FAILED"));
    }

    private RequestPostProcessor actor(String role) {
        return actor(role, TestOrganization.ID);
    }

    private RequestPostProcessor actor(String role, UUID organization) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", admin.toString());
            request.addHeader("X-User-Roles", role);
            request.addHeader("X-Organization-Id", organization.toString());
            return request;
        };
    }
}
