package com.utn.tpi.roadmap;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.controllers.GraphController;
import com.utn.tpi.roadmap.controllers.ProgressController;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Protects the legacy role behavior on student-facing graph and progress reads. */
class LegacyPermissionParityTest {

    @Test
    void graphReadEndpointsKeepTheLegacyStudentRole() throws NoSuchMethodException {
        assertLegacyRoles(GraphController.class.getMethod("getRoadmap", UUID.class, UUID.class,
                Authentication.class));
        assertLegacyRoles(GraphController.class.getMethod("getRoadmapById", UUID.class, UUID.class,
                Authentication.class));
    }

    @Test
    void cohortProgressEndpointsKeepTheLegacyStudentRole() throws NoSuchMethodException {
        assertLegacyRoles(ProgressController.class.getMethod("cohortProgress", UUID.class,
                int.class, int.class, Authentication.class));
        assertLegacyRoles(ProgressController.class.getMethod("cohortProgressInRoadmap", UUID.class,
                int.class, int.class, Authentication.class));
    }

    /** Asserts the explicit legacy roles exposed on an HTTP endpoint. */
    private static void assertLegacyRoles(Method endpoint) {
        RequirePermission permission = endpoint.getAnnotation(RequirePermission.class);

        assertThat(permission).isNotNull();
        assertThat(Arrays.asList(permission.legacyRoles()))
                .containsExactlyInAnyOrder("STUDENT", "ADMIN", "PROFESSOR", "GESTOR");
    }
}
