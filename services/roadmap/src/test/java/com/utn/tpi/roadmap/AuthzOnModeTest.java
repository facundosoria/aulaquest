package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exercises the starter in {@code authz.mode=on} without role headers. */
@WebMvcTest(controllers = AuthzOnModeController.class, properties = "authz.mode=on")
@Import({SecurityConfig.class, AuthzOnModeTest.StubConfig.class})
@EnableWebSecurity
class AuthzOnModeTest {

    private UUID userId;

    @Autowired
    private StubPermissionSource permissions;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void resetPermissions() {
        userId = UUID.randomUUID();
        permissions.grant();
    }

    @Test
    void deniesAPersonWithoutThePermissionEvenWhenRolesAreAbsent() throws Exception {
        mvc.perform(get("/test/graph").with(actingAsPerson()))
                .andExpect(status().isForbidden());
    }

    @Test
    void allowsAPersonHoldingThePermission() throws Exception {
        permissions.grant("roadmap.graph.read");

        mvc.perform(get("/test/graph").with(actingAsPerson()))
                .andExpect(status().isOk());
    }

    @Test
    void doesNotAcceptAnotherPermissionAsTheRequiredOne() throws Exception {
        permissions.grant("roadmap.maintenance.write");

        mvc.perform(get("/test/graph").with(actingAsPerson()))
                .andExpect(status().isForbidden());
    }

    @Test
    void grantsTheMaintenancePermissionOnItsOwnEndpoint() throws Exception {
        permissions.grant("roadmap.maintenance.write");

        mvc.perform(get("/test/maintenance").with(actingAsPerson()))
                .andExpect(status().isOk());
    }

    private RequestPostProcessor actingAsPerson() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            return request;
        };
    }

    /** Source of permissions for the test person. */
    static class StubPermissionSource implements PermissionSource {

        private Set<String> granted = Set.of();

        void grant(String... codes) {
            this.granted = Set.of(codes);
        }

        @Override
        public PermissionSnapshot load(UUID requestedUserId) {
            return new PermissionSnapshot(requestedUserId, TestOrganization.ID, 1L, granted);
        }
    }

    /** Registers the stub source instead of the HTTP one. */
    @TestConfiguration
    static class StubConfig {

        @Bean
        StubPermissionSource stubPermissionSource() {
            return new StubPermissionSource();
        }
    }
}
