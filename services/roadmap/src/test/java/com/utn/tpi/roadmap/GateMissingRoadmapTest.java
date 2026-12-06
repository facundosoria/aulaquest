package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.GateController;
import com.utn.tpi.roadmap.services.GateService;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** M2M callers retain the domain 404 when no roadmap exists. */
@WebMvcTest(GateController.class)
@Import({SecurityConfig.class, RoadmapResolver.class, com.utn.tpi.roadmap.security.LegacyRolePlatformAccess.class})
@EnableWebSecurity
class GateMissingRoadmapTest {

    @Autowired private MockMvc mvc;
    @Autowired private RoadmapResolver resolver;
    @MockitoBean private GateService gateService;
    @MockitoBean private com.utn.tpi.roadmap.common.organization.RoadmapOrganizations organizations;
    @MockitoBean private com.utn.tpi.roadmap.repositories.RoadmapRepository roadmaps;
    @MockitoBean private ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard orgGuard;
    @MockitoBean private com.utn.tpi.roadmap.services.RoadmapManagementService management;
    @MockitoBean private com.utn.tpi.roadmap.services.groups.RoadmapVisibilityService visibility;

    @org.junit.jupiter.api.Test
    void serviceGetsDomainNotFoundForCourseWithoutRoadmap() throws Exception {
        UUID course = UUID.randomUUID();
        UUID node = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        org.mockito.Mockito.lenient().when(gateService.evaluateForMotor(course, node, student, true))
                .thenThrow(new com.utn.tpi.roadmap.common.web.ApiException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "node.not-found"));
        mvc.perform(get("/api/roadmap/courses/{course}/students/{student}/nodes/{node}/eligibility",
                        course, student, node)
                        .header("X-Principal-Type", "service").header("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString())
                        .header("X-Service-Id", "engine-challenge-service")
                        .header("X-Service-Scopes", "roadmap.gate.read"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_NOT_FOUND"));
        org.junit.jupiter.api.Assertions.assertEquals(java.util.Optional.of(
                        com.utn.tpi.roadmap.support.TestOrganization.ID),
                com.utn.tpi.roadmap.common.organization.OrganizationContext.current());
    }
}
